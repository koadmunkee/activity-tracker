package com.activitytracker.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.activitytracker.model.FoodItem;
import com.activitytracker.model.MealItem;
import com.activitytracker.model.PlannedMeal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class MealCloudSynchronizerTest {

    private GoogleOAuthManager.OAuthTokenProvider originalTokenProvider;
    private AtomicInteger tokenFetchCount;

    @Before
    public void setUp() {
        originalTokenProvider = GoogleOAuthManager.getTokenProvider();
        tokenFetchCount = new AtomicInteger(0);
        GoogleOAuthManager.setTokenProviderForTesting(new GoogleOAuthManager.OAuthTokenProvider() {
            @Override
            public String getAccessToken(Context context, String accountName, String scope) {
                tokenFetchCount.incrementAndGet();
                return "test-oauth-token";
            }

            @Override
            public void invalidateToken(Context context, String token) {
                // no-op
            }
        });
    }

    @After
    public void tearDown() {
        GoogleOAuthManager.setTokenProviderForTesting(originalTokenProvider);
    }

    @Test
    public void triggerSyncIfEnabled_whenDisabled_makesZeroAttempts() {
        InMemoryCloudSyncStore store = new InMemoryCloudSyncStore(false, "user@example.com");
        store.addCommittedMeal(createMealWithFood(1L, "2026-12-28", "8:00 AM", "Oats", 60));

        RecordingHttpTransport transport = new RecordingHttpTransport(200, "{}");
        AtomicInteger executorInvocations = new AtomicInteger(0);
        MealCloudSynchronizer synchronizer = new MealCloudSynchronizer(
                null,
                store,
                new CloudStorageClient(transport),
                runnable -> {
                    executorInvocations.incrementAndGet();
                    runnable.run();
                }
        );

        AtomicInteger callbackCount = new AtomicInteger(0);
        boolean initiated = synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
            @Override
            public void onSuccess(MealCloudSynchronizer.SyncResult result) {
                callbackCount.incrementAndGet();
            }

            @Override
            public void onError(String errorMessage) {
                callbackCount.incrementAndGet();
            }
        });

        assertFalse(initiated);
        assertFalse(synchronizer.isSyncInProgress());
        assertEquals(0, executorInvocations.get());
        assertEquals(0, store.getQueryCount());
        assertEquals(0, tokenFetchCount.get());
        assertEquals(0, transport.uploadCount.get());
        assertEquals(0, callbackCount.get());
        assertEquals(1, store.getUnuploadedCommittedMeals().size());
    }

    @Test
    public void triggerSyncIfEnabled_whenEnabled_makesExactlyOneAttemptForAllUnuploadedMeals() {
        InMemoryCloudSyncStore store = new InMemoryCloudSyncStore(true, "user@example.com");
        store.addCommittedMeal(createMealWithFood(1L, "2026-12-27", "8:00 AM", "Oats", 60));
        store.addCommittedMeal(createMealWithFood(2L, "2026-12-28", "12:30 PM", "Chicken", 150));

        RecordingHttpTransport transport = new RecordingHttpTransport(200, "{}");
        AtomicInteger executorInvocations = new AtomicInteger(0);
        MealCloudSynchronizer synchronizer = new MealCloudSynchronizer(
                null,
                store,
                new CloudStorageClient(transport),
                runnable -> {
                    executorInvocations.incrementAndGet();
                    runnable.run();
                }
        );

        AtomicReference<MealCloudSynchronizer.SyncResult> successResult = new AtomicReference<>();
        AtomicReference<String> errorResult = new AtomicReference<>();
        boolean initiated = synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
            @Override
            public void onSuccess(MealCloudSynchronizer.SyncResult result) {
                successResult.set(result);
            }

            @Override
            public void onError(String errorMessage) {
                errorResult.set(errorMessage);
            }
        });

        assertTrue(initiated);
        assertFalse(synchronizer.isSyncInProgress());

        assertEquals(1, executorInvocations.get());
        assertEquals(1, tokenFetchCount.get());
        assertEquals(1, transport.uploadCount.get());
        assertTrue(transport.lastUrl.startsWith(CloudStorageClient.GCS_UPLOAD_URL_PREFIX));
        assertEquals("test-oauth-token", transport.lastToken);
        assertEquals(null, errorResult.get());
        assertEquals(2, successResult.get().uploadedCount);
        assertTrue(successResult.get().success);

        String[] lines = transport.lastBody.trim().split("\n");
        assertEquals(3, lines.length); // header + 2 meals
        assertEquals(MealTsvFormatter.HEADER, lines[0]);
        assertTrue(lines[1].contains("60 Oats;"));
        assertTrue(lines[2].contains("150 Chicken;"));
        assertTrue(store.getUnuploadedCommittedMeals().isEmpty());
    }

    @Test
    public void triggerSyncIfEnabled_onFailure_makesSingleAttemptAndIncludesFailedMealsOnNextCommit() {
        InMemoryCloudSyncStore store = new InMemoryCloudSyncStore(true, "user@example.com");
        store.addCommittedMeal(createMealWithFood(10L, "2026-12-27", "8:00 AM", "Eggs", 100));

        RecordingHttpTransport transport = new RecordingHttpTransport(503, "Service Unavailable");
        MealCloudSynchronizer synchronizer = new MealCloudSynchronizer(
                null,
                store,
                new CloudStorageClient(transport),
                Runnable::run
        );

        AtomicInteger errorCount = new AtomicInteger(0);
        synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
            @Override
            public void onSuccess(MealCloudSynchronizer.SyncResult result) {
            }

            @Override
            public void onError(String errorMessage) {
                errorCount.incrementAndGet();
            }
        });

        // Exactly one attempt on first commit; meal remains unuploaded
        assertEquals(1, transport.uploadCount.get());
        assertEquals(1, errorCount.get());
        assertEquals(1, store.getUnuploadedCommittedMeals().size());

        // Second commit occurs later when network succeeds -> uploads both meals in a single TSV
        store.addCommittedMeal(createMealWithFood(11L, "2026-12-28", "1:00 PM", "Salmon", 200));
        transport.setNextResponse(200, "{}");

        AtomicReference<MealCloudSynchronizer.SyncResult> secondResult = new AtomicReference<>();
        synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
            @Override
            public void onSuccess(MealCloudSynchronizer.SyncResult result) {
                secondResult.set(result);
            }

            @Override
            public void onError(String errorMessage) {
            }
        });

        assertEquals(2, transport.uploadCount.get());
        assertTrue(secondResult.get().success);
        assertEquals(2, secondResult.get().uploadedCount);
        String[] lines = transport.lastBody.trim().split("\n");
        assertEquals(3, lines.length);
        assertTrue(lines[1].contains("100 Eggs;"));
        assertTrue(lines[2].contains("200 Salmon;"));
        assertTrue(store.getUnuploadedCommittedMeals().isEmpty());
    }

    @Test
    public void triggerSyncIfEnabled_skipsEmptyMealsFromTsvAndSkipsUploadWhenOnlyEmptyMealsExist() {
        InMemoryCloudSyncStore store = new InMemoryCloudSyncStore(true, "user@example.com");
        PlannedMeal emptyMeal = new PlannedMeal();
        emptyMeal.setId(20L);
        emptyMeal.setDate("2026-12-28");
        emptyMeal.setMealName("Snack");
        emptyMeal.setCommitted(true);
        store.addCommittedMeal(emptyMeal);

        RecordingHttpTransport transport = new RecordingHttpTransport(200, "{}");
        MealCloudSynchronizer synchronizer = new MealCloudSynchronizer(
                null,
                store,
                new CloudStorageClient(transport),
                Runnable::run
        );

        AtomicReference<MealCloudSynchronizer.SyncResult> resultRef = new AtomicReference<>();
        synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
            @Override
            public void onSuccess(MealCloudSynchronizer.SyncResult result) {
                resultRef.set(result);
            }

            @Override
            public void onError(String errorMessage) {
            }
        });

        assertEquals(0, tokenFetchCount.get());
        assertEquals(0, transport.uploadCount.get());
        assertTrue(resultRef.get().success);
        assertEquals(0, resultRef.get().uploadedCount);
        assertTrue(store.getUnuploadedCommittedMeals().isEmpty());
    }

    @Test
    public void triggerSyncIfEnabled_excludesEmptyMealsWhenMixedWithNonEmptyMeals() {
        InMemoryCloudSyncStore store = new InMemoryCloudSyncStore(true, "user@example.com");
        PlannedMeal emptyMeal = new PlannedMeal();
        emptyMeal.setId(21L);
        emptyMeal.setDate("2026-12-28");
        emptyMeal.setMealName("Empty Snack");
        emptyMeal.setCommitted(true);
        store.addCommittedMeal(emptyMeal);
        store.addCommittedMeal(createMealWithFood(22L, "2026-12-28", "7:00 PM", "Steak", 180));

        RecordingHttpTransport transport = new RecordingHttpTransport(200, "{}");
        MealCloudSynchronizer synchronizer = new MealCloudSynchronizer(
                null,
                store,
                new CloudStorageClient(transport),
                Runnable::run
        );

        AtomicReference<MealCloudSynchronizer.SyncResult> resultRef = new AtomicReference<>();
        synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
            @Override
            public void onSuccess(MealCloudSynchronizer.SyncResult result) {
                resultRef.set(result);
            }

            @Override
            public void onError(String errorMessage) {
            }
        });

        assertEquals(1, transport.uploadCount.get());
        assertTrue(resultRef.get().success);
        assertEquals(1, resultRef.get().uploadedCount);
        String[] lines = transport.lastBody.trim().split("\n");
        assertEquals(2, lines.length); // header + 1 non-empty meal
        assertTrue(lines[1].contains("180 Steak;"));
        assertTrue(store.getUnuploadedCommittedMeals().isEmpty());
    }

    @Test
    public void triggerSyncIfEnabled_runsAsynchronouslyOnBackgroundThread() throws InterruptedException {
        InMemoryCloudSyncStore store = new InMemoryCloudSyncStore(true, "user@example.com");
        store.addCommittedMeal(createMealWithFood(30L, "2026-12-28", "6:00 PM", "Rice", 120));

        AtomicReference<Thread> uploadThread = new AtomicReference<>();
        CountDownLatch startedLatch = new CountDownLatch(1);
        CountDownLatch releaseLatch = new CountDownLatch(1);
        CountDownLatch finishedLatch = new CountDownLatch(1);
        AtomicReference<Boolean> inProgressDuringCallback = new AtomicReference<>();

        CloudStorageClient.HttpTransport asyncCheckingTransport = (url, bearerToken, data, contentType) -> {
            uploadThread.set(Thread.currentThread());
            startedLatch.countDown();
            try {
                releaseLatch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return new CloudStorageClient.HttpResponse(200, "{}");
        };

        ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
        try {
            MealCloudSynchronizer synchronizer = new MealCloudSynchronizer(
                    null,
                    store,
                    new CloudStorageClient(asyncCheckingTransport),
                    bgExecutor
            );

            assertFalse(synchronizer.isSyncInProgress());
            Thread callingThread = Thread.currentThread();
            boolean initiated = synchronizer.triggerSyncIfEnabled(new MealCloudSynchronizer.SyncCallback() {
                @Override
                public void onSuccess(MealCloudSynchronizer.SyncResult result) {
                    inProgressDuringCallback.set(synchronizer.isSyncInProgress());
                    finishedLatch.countDown();
                }

                @Override
                public void onError(String errorMessage) {
                    inProgressDuringCallback.set(synchronizer.isSyncInProgress());
                    finishedLatch.countDown();
                }
            });

            assertTrue(initiated);
            assertTrue("Async upload did not start in time", startedLatch.await(5, TimeUnit.SECONDS));
            assertTrue(synchronizer.isSyncInProgress());

            releaseLatch.countDown();
            assertTrue("Async upload did not complete in time", finishedLatch.await(5, TimeUnit.SECONDS));
            assertEquals(Boolean.FALSE, inProgressDuringCallback.get());
            assertFalse(synchronizer.isSyncInProgress());
            assertNotNull(uploadThread.get());
            assertNotSame(callingThread, uploadThread.get());
            assertTrue(store.getUnuploadedCommittedMeals().isEmpty());
        } finally {
            releaseLatch.countDown();
            bgExecutor.shutdownNow();
        }
    }

    @Test
    public void mealCloudSynchronizer_hasNoPeriodicSchedulingMethods() {
        for (Method method : MealCloudSynchronizer.class.getDeclaredMethods()) {
            String name = method.getName();
            assertFalse("Unexpected periodic sync method: " + name,
                    name.toLowerCase().contains("periodic"));
        }
    }

    private PlannedMeal createMealWithFood(long id, String date, String startTime, String foodName, double weight) {
        PlannedMeal meal = new PlannedMeal();
        meal.setId(id);
        meal.setDate(date);
        meal.setMealName("Meal " + id);
        meal.setStartTime(startTime);
        meal.setTimeZone("America/Los_Angeles");
        meal.setCommitted(true);
        meal.setUploaded(false);

        FoodItem food = new FoodItem();
        food.setId(id);
        food.setName(foodName);
        food.setReferenceWeight(100.0);
        food.setCalories(200.0);
        food.setProtein(20.0);
        food.setCarbohydrates(10.0);
        food.setDigestableCarbs(8.0);
        food.setFiber(2.0);
        food.setFat(5.0);
        food.setSaturatedFat(1.0);
        food.setCholesterol(30.0);

        MealItem item = new MealItem(id, id, id, foodName, weight);
        item.setFoodItem(food);
        meal.addItem(item);
        return meal;
    }

    private static class RecordingHttpTransport implements CloudStorageClient.HttpTransport {
        final AtomicInteger uploadCount = new AtomicInteger(0);
        volatile int statusCode;
        volatile String responseBody;
        volatile String lastUrl;
        volatile String lastToken;
        volatile String lastBody;

        RecordingHttpTransport(int statusCode, String responseBody) {
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }

        void setNextResponse(int statusCode, String responseBody) {
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }

        @Override
        public CloudStorageClient.HttpResponse executeUpload(String url, String bearerToken, byte[] data, String contentType)
                throws IOException {
            uploadCount.incrementAndGet();
            lastUrl = url;
            lastToken = bearerToken;
            lastBody = new String(data, StandardCharsets.UTF_8);
            return new CloudStorageClient.HttpResponse(statusCode, responseBody);
        }
    }

    private static class InMemoryCloudSyncStore implements CloudSyncStore {
        private final List<PlannedMeal> meals = new ArrayList<>();
        private final Set<Long> uploadedIds = new HashSet<>();
        private boolean enabled;
        private String accountName;
        private long lastSyncTimestamp;
        private String lastSyncStatus = "";
        private int queryCount = 0;

        InMemoryCloudSyncStore(boolean enabled, String accountName) {
            this.enabled = enabled;
            this.accountName = accountName;
        }

        void addCommittedMeal(PlannedMeal meal) {
            meals.add(meal);
        }

        int getQueryCount() {
            return queryCount;
        }

        @Override
        public List<PlannedMeal> getUnuploadedCommittedMeals() {
            queryCount++;
            List<PlannedMeal> pending = new ArrayList<>();
            for (PlannedMeal meal : meals) {
                if (meal.isCommitted() && !uploadedIds.contains(meal.getId())) {
                    pending.add(meal);
                }
            }
            return Collections.unmodifiableList(pending);
        }

        @Override
        public void markMealsAsUploaded(List<Long> mealIds) {
            if (mealIds != null) {
                uploadedIds.addAll(mealIds);
            }
        }

        @Override
        public boolean isCloudSyncEnabled() {
            return enabled;
        }

        @Override
        public void setCloudSyncEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        @Override
        public String getCloudAccountName() {
            return accountName;
        }

        @Override
        public void setCloudAccountName(String accountName) {
            this.accountName = accountName;
        }

        @Override
        public long getLastSyncTimestamp() {
            return lastSyncTimestamp;
        }

        @Override
        public void setLastSyncTimestamp(long timestamp) {
            this.lastSyncTimestamp = timestamp;
        }

        @Override
        public String getLastSyncStatus() {
            return lastSyncStatus;
        }

        @Override
        public void setLastSyncStatus(String status) {
            this.lastSyncStatus = status;
        }
    }
}
