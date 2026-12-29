package com.activitytracker.sync;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import com.activitytracker.model.PlannedMeal;
import com.google.android.gms.auth.UserRecoverableAuthException;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Handles single-attempt asynchronous upload of committed meals to Google Cloud Storage
 * bucket "georgeruiz-activity-tracker-meal-v4" as TSV files whenever meals are committed (FR 1.3)
 * or explicitly initiated from the configuration view when enabled (FR 1.4).
 *
 * Authenticates via OAuth 2.0 using Google's standard security utilities (GoogleOAuthManager).
 */
public class MealCloudSynchronizer {

    private static MealCloudSynchronizer sInstance;

    private final Context context;
    private final CloudSyncStore store;
    private final CloudStorageClient storageClient;
    private final Executor executor;
    private final Handler mainHandler;
    private final AtomicInteger inFlightSyncCount = new AtomicInteger(0);

    public static class SyncResult {
        public final int uploadedCount;
        public final String fileName;
        public final String message;
        public final boolean success;
        public final Intent recoveryIntent;

        public SyncResult(int uploadedCount, String fileName, String message, boolean success) {
            this(uploadedCount, fileName, message, success, null);
        }

        public SyncResult(int uploadedCount, String fileName, String message, boolean success, Intent recoveryIntent) {
            this.uploadedCount = uploadedCount;
            this.fileName = fileName != null ? fileName : "";
            this.message = message != null ? message : "";
            this.success = success;
            this.recoveryIntent = recoveryIntent;
        }

        public boolean isUserRecoverable() {
            return recoveryIntent != null;
        }

        @Override
        public String toString() {
            return String.format("SyncResult: %d uploaded to %s (success=%b): %s",
                    uploadedCount, fileName, success, message);
        }
    }

    public interface SyncCallback {
        void onSuccess(SyncResult result);
        void onError(String errorMessage);
        default void onRecoverableAuth(Intent recoveryIntent) {
            onError("NeedRemoteConsent");
        }
    }

    public static synchronized MealCloudSynchronizer getInstance(Context context) {
        if (sInstance == null) {
            Context appContext = context.getApplicationContext();
            sInstance = new MealCloudSynchronizer(appContext,
                    new DefaultCloudSyncStore(appContext),
                    new CloudStorageClient());
        }
        return sInstance;
    }

    public MealCloudSynchronizer(Context context, CloudSyncStore store, CloudStorageClient storageClient) {
        this(context, store, storageClient, Executors.newSingleThreadExecutor());
    }

    public MealCloudSynchronizer(Context context, CloudSyncStore store, CloudStorageClient storageClient, Executor executor) {
        this.context = context;
        this.store = store;
        this.storageClient = storageClient;
        this.executor = executor != null ? executor : Executors.newSingleThreadExecutor();

        Looper looper = null;
        try {
            looper = Looper.getMainLooper();
        } catch (Throwable ignored) {}
        this.mainHandler = (looper != null) ? new Handler(looper) : null;
    }

    private final List<SyncCallback> listeners = new CopyOnWriteArrayList<>();

    public void addListener(SyncCallback listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(SyncCallback listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    /**
     * Returns true while an asynchronous upload attempt is currently queued or running.
     */
    public boolean isSyncInProgress() {
        return inFlightSyncCount.get() > 0;
    }

    /**
     * Makes a single asynchronous attempt to push all unuploaded committed meals
     * if cloud synchronization is enabled (FR 1.3, FR 1.4).
     *
     * @return true if cloud synchronization is enabled and the attempt was initiated, false otherwise.
     */
    public boolean triggerSyncIfEnabled() {
        return triggerSyncIfEnabled(null);
    }

    /**
     * Makes a single asynchronous attempt to push all unuploaded committed meals
     * if cloud synchronization is enabled (FR 1.3, FR 1.4).
     *
     * @return true if cloud synchronization is enabled and the attempt was initiated, false otherwise.
     */
    public boolean triggerSyncIfEnabled(SyncCallback callback) {
        if (store != null && store.isCloudSyncEnabled()) {
            syncPendingMealsAsync(callback);
            return true;
        }
        return false;
    }

    /**
     * Makes a single asynchronous attempt to push all unuploaded committed meals.
     */
    public void syncPendingMealsAsync(SyncCallback callback) {
        inFlightSyncCount.incrementAndGet();
        try {
            executor.execute(() -> {
                SyncResult result = null;
                Throwable error = null;
                try {
                    result = syncPendingMeals();
                } catch (Throwable t) {
                    error = t;
                } finally {
                    inFlightSyncCount.decrementAndGet();
                }

                if (error != null) {
                    postError(callback, error.getMessage());
                } else if (result.success) {
                    postSuccess(callback, result);
                } else if (result.isUserRecoverable()) {
                    postRecoverableAuth(callback, result.recoveryIntent);
                } else {
                    postError(callback, result.message);
                }
            });
        } catch (RuntimeException e) {
            inFlightSyncCount.decrementAndGet();
            throw e;
        }
    }

    /**
     * Performs a single synchronous upload attempt: retrieves all unuploaded committed meals,
     * formats TSV, fetches OAuth 2.0 token, uploads to Cloud Storage, and marks meals as uploaded.
     */
    public synchronized SyncResult syncPendingMeals() {
        if (store == null) {
            return new SyncResult(0, "", "Cloud sync store not initialized", false);
        }
        try {
            List<PlannedMeal> pendingMeals = store.getUnuploadedCommittedMeals();
            if (pendingMeals == null || pendingMeals.isEmpty()) {
                String msg = "No pending committed meals to upload";
                store.setLastSyncStatus(msg);
                return new SyncResult(0, "", msg, true);
            }

            // Filter meals: only committed meals that have food/weight pairs should be written to the TSV file (FR 1.3)
            List<PlannedMeal> mealsToUpload = new ArrayList<>();
            List<Long> allPendingIds = new ArrayList<>();
            for (PlannedMeal m : pendingMeals) {
                if (m != null) {
                    allPendingIds.add(m.getId());
                    if (MealTsvFormatter.hasFoodWeightPairs(m)) {
                        mealsToUpload.add(m);
                    }
                }
            }

            if (mealsToUpload.isEmpty()) {
                // All pending committed meals had no food/weight pairs.
                // Mark them as uploaded so they don't accumulate for subsequent uploads.
                store.markMealsAsUploaded(allPendingIds);
                String msg = "No pending meals with food/weight pairs to upload";
                store.setLastSyncStatus(msg);
                return new SyncResult(0, "", msg, true);
            }

            // 1. Acquire OAuth 2.0 Bearer access token
            String accountName = store.getCloudAccountName();
            String accessToken = GoogleOAuthManager.getAccessToken(context, accountName);
            if (accessToken == null || accessToken.trim().isEmpty()) {
                throw new IllegalStateException("Failed to obtain OAuth 2.0 access token for account: " + accountName);
            }

            // 2. Format meals into 14-column TSV (meals without food/weight pairs are excluded)
            String tsvData = MealTsvFormatter.formatMealsToTsv(mealsToUpload);

            // 3. Generate unique TSV object name: meals_yyyyMMdd_HHmmss_xxx.tsv
            SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
            String timestamp = sdf.format(new Date());
            String fileName = String.format(Locale.US, "meals_%s_%d.tsv", timestamp, mealsToUpload.size());

            // 4. Upload to Cloud Storage bucket
            storageClient.uploadTsv(accessToken, fileName, tsvData);

            // 5. Mark meals as uploaded in SQLite (including empty meals that were skipped)
            store.markMealsAsUploaded(allPendingIds);

            // 6. Record status & timestamp
            long now = System.currentTimeMillis();
            store.setLastSyncTimestamp(now);
            String successMsg = String.format(Locale.US, "Uploaded %d meal(s) successfully as %s",
                    mealsToUpload.size(), fileName);
            store.setLastSyncStatus(successMsg);

            return new SyncResult(mealsToUpload.size(), fileName, successMsg, true);

        } catch (UserRecoverableAuthException urae) {
            Intent recoveryIntent = urae.getIntent();
            String errorMsg = "Google authorization required: " + (urae.getMessage() != null ? urae.getMessage() : "NeedRemoteConsent");
            store.setLastSyncStatus(errorMsg);
            return new SyncResult(0, "", errorMsg, false, recoveryIntent);
        } catch (Exception e) {
            Throwable cause = e.getCause();
            while (cause != null) {
                if (cause instanceof UserRecoverableAuthException) {
                    Intent recoveryIntent = ((UserRecoverableAuthException) cause).getIntent();
                    String errorMsg = "Google authorization required: " + (cause.getMessage() != null ? cause.getMessage() : "NeedRemoteConsent");
                    store.setLastSyncStatus(errorMsg);
                    return new SyncResult(0, "", errorMsg, false, recoveryIntent);
                }
                cause = cause.getCause();
            }
            String errorMsg = e.getMessage() != null ? e.getMessage() : e.toString();
            store.setLastSyncStatus("Upload error: " + errorMsg);
            return new SyncResult(0, "", errorMsg, false);
        }
    }

    private void postSuccess(SyncCallback callback, SyncResult result) {
        Runnable r = () -> {
            if (callback != null) {
                callback.onSuccess(result);
            }
            for (SyncCallback l : listeners) {
                if (l != callback) {
                    l.onSuccess(result);
                }
            }
        };
        if (mainHandler != null) {
            mainHandler.post(r);
        } else {
            r.run();
        }
    }

    private void postRecoverableAuth(SyncCallback callback, Intent recoveryIntent) {
        Runnable r = () -> {
            if (callback != null) {
                callback.onRecoverableAuth(recoveryIntent);
            }
            for (SyncCallback l : listeners) {
                if (l != callback) {
                    l.onRecoverableAuth(recoveryIntent);
                }
            }
        };
        if (mainHandler != null) {
            mainHandler.post(r);
        } else {
            r.run();
        }
    }

    private void postError(SyncCallback callback, String errorMessage) {
        Runnable r = () -> {
            if (callback != null) {
                callback.onError(errorMessage);
            }
            for (SyncCallback l : listeners) {
                if (l != callback) {
                    l.onError(errorMessage);
                }
            }
        };
        if (mainHandler != null) {
            mainHandler.post(r);
        } else {
            r.run();
        }
    }
}
