package com.activitytracker.ui.planning;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.activitytracker.MainActivity;
import com.activitytracker.R;
import com.activitytracker.db.ConfigRepository;
import com.activitytracker.db.FoodRepository;
import com.activitytracker.db.MealRepository;
import com.activitytracker.db.TemplateRepository;
import com.activitytracker.model.FoodItem;
import com.activitytracker.model.MealItem;
import com.activitytracker.model.MealTemplate;
import com.activitytracker.model.NutrientSummary;
import com.activitytracker.model.PlannedMeal;
import com.activitytracker.model.TemplateItem;
import com.activitytracker.sync.MealCloudSynchronizer;
import com.activitytracker.util.DateTimeUtil;
import com.activitytracker.util.NutrientCalculator;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.HorizontalScrollView;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Meal Planning View - default screen of Activity Tracker.
 * Manages daily meal planning, food/weight items, drag-and-drop reordering,
 * insulin & timings, time zone, live aggregations, template/history population,
 * and committing (FR 2.2, FR 2.12).
 */
public class PlanningFragment extends Fragment implements FoodRowAdapter.OnMealItemChangeListener {

    private static final String KEY_ACTIVE_MEAL_ID = "key_active_meal_id";
    private static final String KEY_ACTIVE_MEAL_NAME = "key_active_meal_name";

    private View pinnedHeaderLayout;
    private HorizontalScrollView scrollMealTabs;
    private ChipGroup chipGroupMeals;
    private TextView textDayPrimary;
    private TextView textDaySecondary;
    private TextView textMealAggregationLabel;
    private TextView textMealPrimary;
    private TextView textMealSecondary;

    private TextInputLayout tilMealStartTime;
    private TextInputEditText etMealStartTime;
    private TextInputEditText etInsulinDose;
    private TextInputLayout tilInsulinTime;
    private TextInputEditText etInsulinTime;
    private AutoCompleteTextView actvMealTimeZone;

    private MaterialButton btnPopulateLastMeal;
    private MaterialButton btnPopulateTemplate;
    private MaterialButton btnAddFoodRow;
    private MaterialButton btnCommitDay;
    private MaterialButton btnAddAdHocMeal;
    private MaterialButton btnDeleteAdHocMeal;
    private TextView textAdHocBadge;
    private TextView textAdHocNote;

    private RecyclerView recyclerFoodRows;
    private TextView textEmptyFoodRows;

    private FoodRepository foodRepository;
    private MealRepository mealRepository;
    private TemplateRepository templateRepository;
    private ConfigRepository configRepository;

    private List<PlannedMeal> uncommittedMeals = new ArrayList<>();
    private PlannedMeal activeMeal;
    private long lastActiveMealId = -1;
    private String lastActiveMealName = null;
    private List<FoodItem> availableFoods = new ArrayList<>();
    private PlanningHeaderAdapter headerAdapter;
    private FoodRowAdapter foodRowAdapter;
    private ConcatAdapter concatAdapter;
    private ItemTouchHelper itemTouchHelper;

    private boolean isUpdatingUi = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_planning, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (savedInstanceState != null) {
            lastActiveMealId = savedInstanceState.getLong(KEY_ACTIVE_MEAL_ID, -1);
            lastActiveMealName = savedInstanceState.getString(KEY_ACTIVE_MEAL_NAME);
        }

        Context context = requireContext();
        foodRepository = new FoodRepository(context);
        mealRepository = new MealRepository(context);
        templateRepository = new TemplateRepository(context);
        configRepository = new ConfigRepository(context);

        initViews(view);
        setupListeners();
        loadPlanningData();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (activeMeal != null) {
            outState.putLong(KEY_ACTIVE_MEAL_ID, activeMeal.getId());
            outState.putString(KEY_ACTIVE_MEAL_NAME, activeMeal.getMealName());
        } else if (lastActiveMealId != -1) {
            outState.putLong(KEY_ACTIVE_MEAL_ID, lastActiveMealId);
            outState.putString(KEY_ACTIVE_MEAL_NAME, lastActiveMealName);
        }
    }

    private void initViews(View root) {
        pinnedHeaderLayout = root.findViewById(R.id.pinned_header_layout);
        scrollMealTabs = root.findViewById(R.id.scroll_meal_tabs);
        chipGroupMeals = root.findViewById(R.id.chip_group_meals);
        textDayPrimary = root.findViewById(R.id.text_day_primary_summary);
        textDaySecondary = root.findViewById(R.id.text_day_secondary_summary);
        textMealAggregationLabel = root.findViewById(R.id.text_meal_aggregation_label);
        textMealPrimary = root.findViewById(R.id.text_meal_primary_summary);
        textMealSecondary = root.findViewById(R.id.text_meal_secondary_summary);
        btnAddAdHocMeal = root.findViewById(R.id.btn_add_ad_hoc_meal);

        recyclerFoodRows = root.findViewById(R.id.recycler_food_rows);
        recyclerFoodRows.setLayoutManager(new LinearLayoutManager(requireContext()));

        View headerView = LayoutInflater.from(requireContext())
                .inflate(R.layout.layout_planning_header, recyclerFoodRows, false);

        tilMealStartTime = headerView.findViewById(R.id.til_meal_start_time);
        etMealStartTime = headerView.findViewById(R.id.et_meal_start_time);
        etInsulinDose = headerView.findViewById(R.id.et_insulin_dose);
        tilInsulinTime = headerView.findViewById(R.id.til_insulin_time);
        etInsulinTime = headerView.findViewById(R.id.et_insulin_time);
        actvMealTimeZone = headerView.findViewById(R.id.actv_meal_time_zone);

        if (tilMealStartTime != null) {
            tilMealStartTime.setEndIconVisible(false);
        }
        if (tilInsulinTime != null) {
            tilInsulinTime.setEndIconVisible(false);
        }

        btnPopulateLastMeal = headerView.findViewById(R.id.btn_populate_last_meal);
        btnPopulateTemplate = headerView.findViewById(R.id.btn_populate_template);
        btnAddFoodRow = headerView.findViewById(R.id.btn_add_food_row);
        btnCommitDay = headerView.findViewById(R.id.btn_commit_day);
        btnDeleteAdHocMeal = headerView.findViewById(R.id.btn_delete_ad_hoc_meal);
        textAdHocBadge = headerView.findViewById(R.id.text_ad_hoc_badge);
        textAdHocNote = headerView.findViewById(R.id.text_ad_hoc_note);
        textEmptyFoodRows = headerView.findViewById(R.id.text_empty_food_rows);

        headerAdapter = new PlanningHeaderAdapter(headerView);
        foodRowAdapter = new FoodRowAdapter(
                requireContext(),
                new ArrayList<>(),
                availableFoods,
                foodRepository,
                this,
                this::startDragForViewHolder
        );
        concatAdapter = new ConcatAdapter(headerAdapter, foodRowAdapter);
        recyclerFoodRows.setAdapter(concatAdapter);

        FoodRowTouchHelperCallback touchHelperCallback = new FoodRowTouchHelperCallback(
                new FoodRowTouchHelperCallback.DragActionListener() {
                    @Override
                    public boolean onMoveItem(int fromPosition, int toPosition) {
                        return handleMoveFoodRow(fromPosition, toPosition);
                    }

                    @Override
                    public void onReorderFinished() {
                        handleFoodRowReorderFinished();
                    }
                }
        );
        itemTouchHelper = new ItemTouchHelper(touchHelperCallback);
        itemTouchHelper.attachToRecyclerView(recyclerFoodRows);
    }

    private void setupListeners() {
        // Meal Start Time picker & inline clear action
        etMealStartTime.setOnClickListener(v -> showTimePicker(
                activeMeal != null ? activeMeal.getStartTime() : "",
                new OnTimeChangeListener() {
                    @Override
                    public void onTimeSelected(int hour, int minute) {
                        setMealStartTime(DateTimeUtil.formatTime(hour, minute));
                    }

                    @Override
                    public void onTimeCleared() {
                        clearMealStartTime();
                    }
                }));
        if (tilMealStartTime != null) {
            tilMealStartTime.setEndIconOnClickListener(v -> clearMealStartTime());
        }

        // Insulin Injection Time picker & inline clear action
        etInsulinTime.setOnClickListener(v -> showTimePicker(
                activeMeal != null ? activeMeal.getInsulinTime() : "",
                new OnTimeChangeListener() {
                    @Override
                    public void onTimeSelected(int hour, int minute) {
                        setInsulinTime(DateTimeUtil.formatTime(hour, minute));
                    }

                    @Override
                    public void onTimeCleared() {
                        clearInsulinTime();
                    }
                }));
        if (tilInsulinTime != null) {
            tilInsulinTime.setEndIconOnClickListener(v -> clearInsulinTime());
        }

        // Insulin dose input
        etInsulinDose.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (isUpdatingUi || activeMeal == null) return;
                String text = s != null ? s.toString().trim() : "";
                double dose = 0.0;
                if (!text.isEmpty()) {
                    try {
                        dose = Double.parseDouble(text);
                    } catch (NumberFormatException ignored) {}
                }
                activeMeal.setInsulinDose(dose);
                mealRepository.saveOrUpdateMeal(activeMeal);
            }
        });

        // Time Zone selector & editor (FR 2.2)
        if (actvMealTimeZone != null) {
            String[] availableTimeZones = TimeZone.getAvailableIDs();
            java.util.Arrays.sort(availableTimeZones);
            ArrayAdapter<String> tzAdapter = new ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_dropdown_item_1line, availableTimeZones);
            actvMealTimeZone.setAdapter(tzAdapter);

            actvMealTimeZone.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(Editable s) {
                    if (isUpdatingUi || activeMeal == null) return;
                    String tz = s != null ? s.toString().trim() : "";
                    activeMeal.setTimeZone(tz);
                    mealRepository.saveOrUpdateMeal(activeMeal);
                }
            });

            actvMealTimeZone.setOnItemClickListener((parent, view1, position, id) -> {
                if (activeMeal == null) return;
                String selected = (String) parent.getItemAtPosition(position);
                activeMeal.setTimeZone(selected);
                mealRepository.saveOrUpdateMeal(activeMeal);
            });
        }

        // Add food row
        btnAddFoodRow.setOnClickListener(v -> {
            if (activeMeal != null) {
                MealItem newItem = new MealItem();
                newItem.setMealId(activeMeal.getId());
                activeMeal.addItem(newItem);
                if (foodRowAdapter != null) {
                    foodRowAdapter.notifyItemInserted(activeMeal.getItems().size() - 1);
                }
                updateEmptyState();
                updateAggregationCards();
                mealRepository.saveOrUpdateMeal(activeMeal);
            }
        });

        // Populate from last committed meal with same name (FR 2.6)
        btnPopulateLastMeal.setOnClickListener(v -> populateFromMostRecentCommittedMeal());

        // Populate from template (FR 2.7)
        btnPopulateTemplate.setOnClickListener(v -> showTemplateSelectionDialog());

        // Commit Day's Meals (FR 2.3 & FR 2.8)
        btnCommitDay.setOnClickListener(v -> handleCommitDaysMeals());

        // Add Ad Hoc Meal (FR 2.9)
        if (btnAddAdHocMeal != null) {
            btnAddAdHocMeal.setOnClickListener(v -> showAddAdHocMealDialog());
        }

        // Delete Ad Hoc Meal (FR 2.9)
        if (btnDeleteAdHocMeal != null) {
            btnDeleteAdHocMeal.setOnClickListener(v -> confirmDeleteAdHocMeal());
        }
    }

    /**
     * Resolves the meal to select, preserving the meal that was active or previously viewed
     * when focus was lost or instance state was saved.
     */
    public static PlannedMeal resolveMealToSelect(List<PlannedMeal> uncommittedMeals,
                                                  PlannedMeal activeMeal,
                                                  long lastActiveMealId,
                                                  String lastActiveMealName) {
        if (uncommittedMeals == null || uncommittedMeals.isEmpty()) {
            return null;
        }
        long targetId = (activeMeal != null) ? activeMeal.getId() : lastActiveMealId;
        String targetName = (activeMeal != null) ? activeMeal.getMealName() : lastActiveMealName;

        if (targetId != -1) {
            for (PlannedMeal m : uncommittedMeals) {
                if (m.getId() == targetId) {
                    return m;
                }
            }
        }
        if (targetName != null && !targetName.isEmpty()) {
            for (PlannedMeal m : uncommittedMeals) {
                if (targetName.equals(m.getMealName())) {
                    return m;
                }
            }
        }
        return uncommittedMeals.get(0);
    }

    public void loadPlanningData() {
        List<String> configuredMealNames = configRepository.getConfiguredMealNames();
        availableFoods = foodRepository.getUnarchivedFoods();
        uncommittedMeals = mealRepository.getUncommittedMeals(configuredMealNames);

        PlannedMeal mealToSelect = resolveMealToSelect(uncommittedMeals, activeMeal, lastActiveMealId, lastActiveMealName);
        setupMealSelectorTabs(mealToSelect);

        if (mealToSelect != null) {
            selectMeal(mealToSelect);
        } else {
            selectMeal(null);
        }
    }

    public PlannedMeal getActiveMeal() {
        return activeMeal;
    }

    public long getLastActiveMealId() {
        return lastActiveMealId;
    }

    public String getLastActiveMealName() {
        return lastActiveMealName;
    }

    private void setupMealSelectorTabs() {
        setupMealSelectorTabs(activeMeal);
    }

    private void setupMealSelectorTabs(PlannedMeal mealToSelect) {
        chipGroupMeals.removeAllViews();
        for (int i = 0; i < uncommittedMeals.size(); i++) {
            PlannedMeal meal = uncommittedMeals.get(i);
            Chip chip = new Chip(requireContext());
            String title = meal.getMealName();
            if (meal.isAdHoc()) {
                title += " (" + getString(R.string.ad_hoc_badge) + ")";
            }
            chip.setText(title);
            chip.setCheckable(true);
            chip.setTag(meal.getId());
            chip.setId(View.generateViewId());
            final PlannedMeal targetMeal = meal;
            chip.setOnClickListener(v -> selectMeal(targetMeal));
            chipGroupMeals.addView(chip);

            if (mealToSelect != null && mealToSelect.getId() == meal.getId()) {
                chip.setChecked(true);
            } else if (mealToSelect == null && i == 0) {
                chip.setChecked(true);
            }
        }
    }

    private void selectChipForMeal(PlannedMeal meal) {
        if (meal == null || chipGroupMeals == null) return;
        for (int i = 0; i < chipGroupMeals.getChildCount(); i++) {
            View child = chipGroupMeals.getChildAt(i);
            if (child instanceof Chip) {
                Chip chip = (Chip) child;
                Object tag = chip.getTag();
                if (tag instanceof Long && (Long) tag == meal.getId()) {
                    chip.setChecked(true);
                    if (scrollMealTabs != null) {
                        scrollMealTabs.post(() -> {
                            int scrollTo = chip.getLeft() - 40;
                            scrollMealTabs.smoothScrollTo(Math.max(0, scrollTo), 0);
                        });
                    }
                    break;
                }
            }
        }
    }

    private void selectMeal(PlannedMeal meal) {
        long previousMealId = (this.activeMeal != null) ? this.activeMeal.getId() : -1;
        this.activeMeal = meal;
        if (meal != null) {
            this.lastActiveMealId = meal.getId();
            this.lastActiveMealName = meal.getMealName();
        }
        selectChipForMeal(meal);
        isUpdatingUi = true;

        if (meal == null) {
            if (textAdHocBadge != null) textAdHocBadge.setVisibility(View.GONE);
            if (btnDeleteAdHocMeal != null) btnDeleteAdHocMeal.setVisibility(View.GONE);
            if (textAdHocNote != null) textAdHocNote.setVisibility(View.GONE);
            updateTimeField(tilMealStartTime, etMealStartTime, "");
            updateTimeField(tilInsulinTime, etInsulinTime, "");
            if (etInsulinDose != null) etInsulinDose.setText("");
            if (actvMealTimeZone != null) actvMealTimeZone.setText("", false);
            if (foodRowAdapter != null) {
                foodRowAdapter.setData(new ArrayList<>(), availableFoods);
            }
            updateEmptyState();
            updateAggregationCards();
            isUpdatingUi = false;
            return;
        }

        // FR 2.9: Ad hoc meals cannot be populated from a prior day, but can be from templates.
        if (meal.isAdHoc()) {
            if (textAdHocBadge != null) textAdHocBadge.setVisibility(View.VISIBLE);
            if (btnDeleteAdHocMeal != null) btnDeleteAdHocMeal.setVisibility(View.VISIBLE);
            btnPopulateLastMeal.setEnabled(false);
            btnPopulateLastMeal.setAlpha(0.45f);
            btnPopulateLastMeal.setText(R.string.copy_last);
            btnPopulateLastMeal.setContentDescription(String.format(Locale.US, "Copy Last %s", meal.getMealName()));
            if (textAdHocNote != null) textAdHocNote.setVisibility(View.VISIBLE);
        } else {
            if (textAdHocBadge != null) textAdHocBadge.setVisibility(View.GONE);
            if (btnDeleteAdHocMeal != null) btnDeleteAdHocMeal.setVisibility(View.GONE);
            btnPopulateLastMeal.setEnabled(true);
            btnPopulateLastMeal.setAlpha(1.0f);
            btnPopulateLastMeal.setText(R.string.copy_last);
            btnPopulateLastMeal.setContentDescription(String.format(Locale.US, "Copy Last %s", meal.getMealName()));
            if (textAdHocNote != null) textAdHocNote.setVisibility(View.GONE);
        }
        btnPopulateTemplate.setEnabled(true);

        textMealAggregationLabel.setText(String.format(Locale.US, "MEAL TOTAL (%s):", meal.getMealName()));

        updateTimeField(tilMealStartTime, etMealStartTime, meal.getStartTime());
        updateTimeField(tilInsulinTime, etInsulinTime, meal.getInsulinTime());
        if (meal.getInsulinDose() > 0) {
            etInsulinDose.setText(String.format(Locale.US, "%.1f", meal.getInsulinDose()));
        } else {
            etInsulinDose.setText("");
        }

        if (actvMealTimeZone != null) {
            String tz = meal.getTimeZone();
            if (tz == null || tz.trim().isEmpty()) {
                try {
                    tz = TimeZone.getDefault().getID();
                } catch (Exception e) {
                    tz = "UTC";
                }
                meal.setTimeZone(tz);
                mealRepository.saveOrUpdateMeal(meal);
            }
            actvMealTimeZone.setText(tz, false);
        }

        if (foodRowAdapter != null) {
            foodRowAdapter.setData(meal.getItems(), availableFoods);
        }
        if (previousMealId != -1 && previousMealId != meal.getId() && recyclerFoodRows != null) {
            recyclerFoodRows.scrollToPosition(0);
        }

        updateEmptyState();
        updateAggregationCards();
        isUpdatingUi = false;
    }

    private void updateEmptyState() {
        if (activeMeal == null || activeMeal.getItems().isEmpty()) {
            textEmptyFoodRows.setVisibility(View.VISIBLE);
        } else {
            textEmptyFoodRows.setVisibility(View.GONE);
        }
    }

    private void startDragForViewHolder(@NonNull RecyclerView.ViewHolder viewHolder) {
        clearFoodRowFocus();
        if (itemTouchHelper != null) {
            itemTouchHelper.startDrag(viewHolder);
        }
    }

    private void clearFoodRowFocus() {
        View focused = recyclerFoodRows != null ? recyclerFoodRows.findFocus() : null;
        if (focused != null) {
            if (focused instanceof AutoCompleteTextView) {
                ((AutoCompleteTextView) focused).dismissDropDown();
            }
            if (pinnedHeaderLayout != null) {
                pinnedHeaderLayout.requestFocus();
            } else {
                focused.clearFocus();
            }
        }
    }

    private boolean handleMoveFoodRow(int fromPosition, int toPosition) {
        if (activeMeal == null) {
            return false;
        }
        if (activeMeal.moveItem(fromPosition, toPosition)) {
            if (foodRowAdapter != null) {
                foodRowAdapter.notifyItemMoved(fromPosition, toPosition);
            }
            return true;
        }
        return false;
    }

    private void handleFoodRowReorderFinished() {
        if (activeMeal != null) {
            mealRepository.saveOrUpdateMeal(activeMeal);
        }
    }

    @Override
    public void onMealItemChanged() {
        if (activeMeal != null) {
            updateAggregationCards();
            mealRepository.saveOrUpdateMeal(activeMeal);
        }
    }

    @Override
    public void onMealItemDeleted(int position) {
        if (activeMeal != null && position >= 0 && position < activeMeal.getItems().size()) {
            activeMeal.removeItem(position);
            if (foodRowAdapter != null) {
                foodRowAdapter.notifyItemRemoved(position);
            }
            updateEmptyState();
            updateAggregationCards();
            mealRepository.saveOrUpdateMeal(activeMeal);
        }
    }

    /**
     * Updates both day level and meal level aggregations (FR 2.4).
     * Pinned at the top to be always visible.
     */
    private void updateAggregationCards() {
        // Day level aggregation
        NutrientSummary daySummary = NutrientCalculator.aggregateDayNutrients(uncommittedMeals);
        textDayPrimary.setText(String.format(Locale.US,
                "%.0f kcal | C: %.1fg | P: %.1fg | F: %.1fg (Sat: %.1fg)",
                daySummary.getCalories(),
                daySummary.getDigestableCarbs(),
                daySummary.getProtein(),
                daySummary.getFat(),
                daySummary.getSaturatedFat()));

        textDaySecondary.setText(String.format(Locale.US,
                "Day Sec: Fib %s • Chol %s • Carbs %s • Ω3 %s • Ω6 %s",
                daySummary.getFormattedFiber(),
                daySummary.getFormattedCholesterol(),
                daySummary.getFormattedCarbohydrates(),
                daySummary.getFormattedOmega3(),
                daySummary.getFormattedOmega6()));

        // Meal level aggregation
        if (activeMeal != null) {
            NutrientSummary mealSummary = activeMeal.getNutrientSummary();
            textMealPrimary.setText(String.format(Locale.US,
                    "%.0f kcal | C: %.1fg | P: %.1fg | F: %.1fg (Sat: %.1fg)",
                    mealSummary.getCalories(),
                    mealSummary.getDigestableCarbs(),
                    mealSummary.getProtein(),
                    mealSummary.getFat(),
                    mealSummary.getSaturatedFat()));

            textMealSecondary.setText(String.format(Locale.US,
                    "Meal Sec: Fib %s • Chol %s • Carbs %s • Ω3 %s • Ω6 %s",
                    mealSummary.getFormattedFiber(),
                    mealSummary.getFormattedCholesterol(),
                    mealSummary.getFormattedCarbohydrates(),
                    mealSummary.getFormattedOmega3(),
                    mealSummary.getFormattedOmega6()));
        } else {
            textMealPrimary.setText("0 kcal | C: 0g | P: 0g | F: 0g (Sat: 0g)");
            textMealSecondary.setText("Meal Sec: Fib 0g • Chol 0mg • Carbs 0g • Ω3 0g • Ω6 0g");
        }
    }

    /**
     * Returns true if the meal currently contains food/weight pairs that would be overwritten
     * when populating from a prior committed meal or a template (FR 2.6, FR 2.7).
     */
    public static boolean shouldConfirmOverwrite(@Nullable PlannedMeal meal) {
        return meal != null && meal.hasFood();
    }

    /**
     * Executes {@code applyAction} immediately if {@code targetMeal} has no food/weight pairs,
     * or delegates to {@code showConfirmationDialog} to warn the user before overwriting
     * existing food/weight pairs (FR 2.6, FR 2.7).
     */
    static void runWithOverwriteConfirmation(@Nullable PlannedMeal targetMeal,
                                             @NonNull Runnable showConfirmationDialog,
                                             @NonNull Runnable applyAction) {
        if (targetMeal == null) {
            return;
        }
        if (shouldConfirmOverwrite(targetMeal)) {
            showConfirmationDialog.run();
        } else {
            applyAction.run();
        }
    }

    static void copyMealContents(@NonNull PlannedMeal targetMeal, @NonNull PlannedMeal sourceMeal) {
        targetMeal.getItems().clear();
        for (MealItem sourceItem : sourceMeal.getItems()) {
            MealItem copyItem = new MealItem();
            copyItem.setMealId(targetMeal.getId());
            copyItem.setFoodId(sourceItem.getFoodId());
            copyItem.setFoodName(sourceItem.getFoodName());
            copyItem.setWeight(sourceItem.getWeight());
            copyItem.setFoodItem(sourceItem.getFoodItem());
            targetMeal.addItem(copyItem);
        }
        targetMeal.setInsulinDose(sourceMeal.getInsulinDose());
    }

    static void copyTemplateContents(@NonNull PlannedMeal targetMeal, @NonNull MealTemplate template) {
        targetMeal.getItems().clear();
        for (TemplateItem tItem : template.getItems()) {
            MealItem mItem = new MealItem();
            mItem.setMealId(targetMeal.getId());
            mItem.setFoodId(tItem.getFoodId());
            mItem.setFoodName(tItem.getFoodName());
            mItem.setWeight(tItem.getWeight());
            mItem.setFoodItem(tItem.getFoodItem());
            targetMeal.addItem(mItem);
        }
        targetMeal.setInsulinDose(template.getInsulinDose());
    }

    private void showOverwriteConfirmationDialog(@NonNull String message, @NonNull Runnable onConfirm) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.overwrite_meal_confirm_title)
                .setMessage(message)
                .setPositiveButton(R.string.action_overwrite, (dialog, which) -> onConfirm.run())
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    /**
     * FR 2.6: Populates food & weight pairs and insulin dosage amount from
     * the most recently committed meal with the same name.
     * Shows a confirmation dialogue warning that existing food/weight pairs will
     * be overwritten if any exist.
     */
    private void populateFromMostRecentCommittedMeal() {
        clearFoodRowFocus();
        if (activeMeal == null) return;
        if (activeMeal.isAdHoc()) {
            Snackbar.make(requireView(), R.string.ad_hoc_cannot_populate_prior_day, Snackbar.LENGTH_LONG).show();
            return;
        }
        final PlannedMeal targetMeal = activeMeal;
        final PlannedMeal lastCommitted = mealRepository.getMostRecentCommittedMealByName(targetMeal.getMealName());
        if (lastCommitted == null) {
            Snackbar.make(requireView(),
                    String.format(getString(R.string.no_recent_meal_found), targetMeal.getMealName()),
                    Snackbar.LENGTH_LONG).show();
            return;
        }

        Runnable applyAction = () -> applyCommittedMeal(targetMeal, lastCommitted);
        String displayDate = DateTimeUtil.formatDisplayDate(lastCommitted.getDate());
        String confirmMessage = !displayDate.isEmpty()
                ? getString(R.string.overwrite_from_last_meal_confirm_msg_with_date,
                        targetMeal.getMealName(), displayDate)
                : getString(R.string.overwrite_from_last_meal_confirm_msg,
                        targetMeal.getMealName());

        runWithOverwriteConfirmation(
                targetMeal,
                () -> showOverwriteConfirmationDialog(confirmMessage, applyAction),
                applyAction
        );
    }

    private void applyCommittedMeal(@NonNull PlannedMeal targetMeal, @NonNull PlannedMeal lastCommitted) {
        copyMealContents(targetMeal, lastCommitted);
        mealRepository.saveOrUpdateMeal(targetMeal);
        if (activeMeal == targetMeal) {
            selectMeal(targetMeal);
        } else {
            updateAggregationCards();
        }

        View rootView = getView();
        if (rootView != null) {
            Snackbar.make(rootView,
                    String.format("Populated %s from committed meal on %s", targetMeal.getMealName(), lastCommitted.getDate()),
                    Snackbar.LENGTH_SHORT).show();
        }
    }

    /**
     * FR 2.7: Populates food & weight pairs and insulin dosage amount from a template.
     * Shows a confirmation dialogue warning that existing food/weight pairs will
     * be overwritten if any exist.
     */
    private void showTemplateSelectionDialog() {
        clearFoodRowFocus();
        if (activeMeal == null) return;
        final PlannedMeal targetMeal = activeMeal;
        List<MealTemplate> templates = templateRepository.getAllTemplates();
        if (templates.isEmpty()) {
            Toast.makeText(requireContext(), "No templates available. Create one in the Templates tab.", Toast.LENGTH_SHORT).show();
            return;
        }

        String[] templateNames = new String[templates.size()];
        for (int i = 0; i < templates.size(); i++) {
            templateNames[i] = templates.get(i).getTemplateName();
        }

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.select_template_title)
                .setItems(templateNames, (dialog, which) -> {
                    MealTemplate selected = templates.get(which);
                    Runnable applyAction = () -> applyTemplateToMeal(targetMeal, selected);
                    String confirmMessage = getString(
                            R.string.overwrite_from_template_confirm_msg,
                            targetMeal.getMealName(),
                            selected.getTemplateName());
                    runWithOverwriteConfirmation(
                            targetMeal,
                            () -> showOverwriteConfirmationDialog(confirmMessage, applyAction),
                            applyAction
                    );
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void applyTemplateToMeal(@NonNull PlannedMeal targetMeal, @NonNull MealTemplate template) {
        copyTemplateContents(targetMeal, template);
        mealRepository.saveOrUpdateMeal(targetMeal);
        if (activeMeal == targetMeal) {
            selectMeal(targetMeal);
        } else {
            updateAggregationCards();
        }

        View rootView = getView();
        if (rootView != null) {
            Snackbar.make(rootView, "Loaded template: " + template.getTemplateName(), Snackbar.LENGTH_SHORT).show();
        }
    }

    /**
     * FR 2.3, FR 2.8, FR 2.10, FR 2.11: Committing the day's meals.
     * Validates that all food rows have recognized food and defined weight (FR 2.8).
     * Validates that if a meal has food it defines a meal start time (FR 2.10).
     * Validates that if a meal has non-zero insulin it defines an insulin dosage time (FR 2.11).
     * Prompts for date associated with meals (defaulted to today).
     */
    private void handleCommitDaysMeals() {
        // Validation check (FR 2.8, FR 2.10, FR 2.11)
        StringBuilder errorMsg = new StringBuilder();
        for (PlannedMeal meal : uncommittedMeals) {
            // FR 2.8: Unrecognized food or undefined weight
            for (int i = 0; i < meal.getItems().size(); i++) {
                MealItem item = meal.getItems().get(i);
                if (item.getFoodItem() == null || item.getFoodItem().getId() <= 0) {
                    errorMsg.append("• ").append(meal.getMealName())
                            .append(" row ").append(i + 1)
                            .append(" has unrecognized food (\"")
                            .append(item.getFoodName())
                            .append("\").\n");
                }
                if (item.getWeight() <= 0) {
                    errorMsg.append("• ").append(meal.getMealName())
                            .append(" row ").append(i + 1)
                            .append(" has undefined or zero weight.\n");
                }
            }

            // FR 2.10: If a meal has food but does not define meal time
            if (meal.hasMissingMealTime()) {
                errorMsg.append("• ")
                        .append(getString(R.string.error_commit_missing_meal_time, meal.getMealName()))
                        .append("\n");
            }

            // FR 2.11: If a meal has non zero insulin but does not define insulin dosage time
            if (meal.hasMissingInsulinTime()) {
                errorMsg.append("• ")
                        .append(getString(R.string.error_commit_missing_insulin_time, meal.getMealName(), meal.getInsulinDose()))
                        .append("\n");
            }
        }

        if (errorMsg.length() > 0) {
            new AlertDialog.Builder(requireContext())
                    .setTitle("Cannot Commit Meals")
                    .setMessage(getString(R.string.error_commit_validation, "\n\n" + errorMsg.toString()))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        // Prompt for date (FR 2.3: defaulted to today's date)
        Calendar now = Calendar.getInstance();
        DatePickerDialog datePickerDialog = new DatePickerDialog(requireContext(),
                (view, year, month, dayOfMonth) -> {
                    String selectedDate = DateTimeUtil.formatDate(year, month, dayOfMonth);
                    commitMealsForDate(selectedDate);
                },
                now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH));

        datePickerDialog.setTitle(R.string.prompt_commit_date_title);
        datePickerDialog.show();
    }

    private void commitMealsForDate(String date) {
        mealRepository.commitDayMeals(date, uncommittedMeals);

        // On successful commit, the meals disappear from the meal planning view (FR 2.3).
        lastActiveMealId = -1;
        lastActiveMealName = null;
        activeMeal = null;
        loadPlanningData();

        Snackbar.make(requireView(),
                String.format(getString(R.string.commit_success), DateTimeUtil.formatDisplayDate(date)),
                Snackbar.LENGTH_LONG).show();

        // Trigger a single asynchronous cloud upload attempt if enabled (FR 1.3)
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).onMealsCommitted();
        } else {
            MealCloudSynchronizer.getInstance(requireContext()).triggerSyncIfEnabled();
        }
    }

    /**
     * FR 2.9: Adds an ad hoc meal to the current plan.
     */
    private void showAddAdHocMealDialog() {
        final Context context = requireContext();
        EditText input = new EditText(context);
        input.setHint(R.string.dialog_add_ad_hoc_hint);
        input.setSingleLine(true);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(context);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = pad;
        params.rightMargin = pad;
        input.setLayoutParams(params);
        container.addView(input);

        new AlertDialog.Builder(context)
                .setTitle(R.string.dialog_add_ad_hoc_title)
                .setView(container)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        name = "Ad Hoc Meal";
                    }
                    PlannedMeal newMeal = mealRepository.createAdHocMeal(name);
                    uncommittedMeals.add(newMeal);
                    setupMealSelectorTabs(newMeal);
                    selectMeal(newMeal);
                    Snackbar.make(requireView(),
                            String.format(getString(R.string.ad_hoc_meal_added), newMeal.getMealName()),
                            Snackbar.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    /**
     * FR 2.9: Deletes the currently selected ad hoc meal from the plan.
     */
    private void confirmDeleteAdHocMeal() {
        if (activeMeal == null || !activeMeal.isAdHoc()) return;
        final PlannedMeal mealToDelete = activeMeal;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.delete_ad_hoc_meal)
                .setMessage(String.format(getString(R.string.confirm_delete_ad_hoc_meal), mealToDelete.getMealName()))
                .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                    mealRepository.deleteMeal(mealToDelete.getId());
                    uncommittedMeals.remove(mealToDelete);
                    Snackbar.make(requireView(),
                            String.format(getString(R.string.ad_hoc_meal_deleted), mealToDelete.getMealName()),
                            Snackbar.LENGTH_SHORT).show();
                    PlannedMeal nextMeal = !uncommittedMeals.isEmpty() ? uncommittedMeals.get(0) : null;
                    setupMealSelectorTabs(nextMeal);
                    selectMeal(nextMeal);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void setMealStartTime(@Nullable String timeStr) {
        String normalized = timeStr != null ? timeStr.trim() : "";
        updateTimeField(tilMealStartTime, etMealStartTime, normalized);
        if (activeMeal != null) {
            activeMeal.setStartTime(normalized);
            mealRepository.saveOrUpdateMeal(activeMeal);
        }
    }

    private void clearMealStartTime() {
        setMealStartTime("");
    }

    private void setInsulinTime(@Nullable String timeStr) {
        String normalized = timeStr != null ? timeStr.trim() : "";
        updateTimeField(tilInsulinTime, etInsulinTime, normalized);
        if (activeMeal != null) {
            activeMeal.setInsulinTime(normalized);
            mealRepository.saveOrUpdateMeal(activeMeal);
        }
    }

    private void clearInsulinTime() {
        setInsulinTime("");
    }

    private void updateTimeField(@Nullable TextInputLayout til,
                                 @Nullable TextInputEditText et,
                                 @Nullable String timeValue) {
        String normalized = timeValue != null ? timeValue.trim() : "";
        if (et != null) {
            et.setText(normalized);
        }
        if (til != null) {
            til.setEndIconVisible(!normalized.isEmpty());
        }
    }

    private interface OnTimeChangeListener {
        void onTimeSelected(int hourOfDay, int minute);
        void onTimeCleared();
    }

    private void showTimePicker(@Nullable String currentTime, OnTimeChangeListener listener) {
        Calendar cal = DateTimeUtil.parseTime(currentTime);
        if (cal == null) {
            cal = Calendar.getInstance();
        }
        TimePickerDialog dialog = new TimePickerDialog(
                requireContext(),
                (view, hourOfDay, minute) -> listener.onTimeSelected(hourOfDay, minute),
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                false
        );
        dialog.setButton(
                DialogInterface.BUTTON_NEUTRAL,
                getString(R.string.action_clear),
                (d, which) -> listener.onTimeCleared()
        );
        dialog.show();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadPlanningData();
    }

    @Override
    public void onDestroyView() {
        if (itemTouchHelper != null) {
            itemTouchHelper.attachToRecyclerView(null);
            itemTouchHelper = null;
        }
        if (recyclerFoodRows != null) {
            recyclerFoodRows.setAdapter(null);
        }
        super.onDestroyView();
    }
}
