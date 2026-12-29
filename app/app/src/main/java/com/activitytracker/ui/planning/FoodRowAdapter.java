package com.activitytracker.ui.planning;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AutoCompleteTextView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.activitytracker.R;
import com.activitytracker.db.FoodRepository;
import com.activitytracker.model.FoodItem;
import com.activitytracker.model.MealItem;
import com.activitytracker.model.NutrientSummary;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * RecyclerView Adapter for planning view food & weight rows.
 * Implements requirement: weight adjustments do not update nutrient rollups
 * until focus is lost or enter is pressed, and supports vertical drag-and-drop
 * reordering via drag handle or non-input card long-press (FR 2.12).
 */
public class FoodRowAdapter extends RecyclerView.Adapter<FoodRowAdapter.FoodRowViewHolder> {

    public interface OnMealItemChangeListener {
        void onMealItemChanged();
        void onMealItemDeleted(int position);
    }

    public interface OnStartDragListener {
        void onStartDrag(@NonNull RecyclerView.ViewHolder viewHolder);
    }

    private final Context context;
    private List<MealItem> items;
    private List<FoodItem> availableFoods;
    private final FoodRepository foodRepository;
    private final OnMealItemChangeListener changeListener;
    @Nullable
    private final OnStartDragListener dragStartListener;

    public FoodRowAdapter(Context context, List<MealItem> items, List<FoodItem> availableFoods,
                          FoodRepository foodRepository, OnMealItemChangeListener changeListener) {
        this(context, items, availableFoods, foodRepository, changeListener, null);
    }

    public FoodRowAdapter(Context context, List<MealItem> items, List<FoodItem> availableFoods,
                          FoodRepository foodRepository, OnMealItemChangeListener changeListener,
                          @Nullable OnStartDragListener dragStartListener) {
        this.context = context;
        this.items = items != null ? items : new ArrayList<>();
        this.availableFoods = availableFoods != null ? availableFoods : new ArrayList<>();
        this.foodRepository = foodRepository;
        this.changeListener = changeListener;
        this.dragStartListener = dragStartListener;
    }

    public void setData(@Nullable List<MealItem> newItems, @Nullable List<FoodItem> newAvailableFoods) {
        this.items = newItems != null ? newItems : new ArrayList<>();
        this.availableFoods = newAvailableFoods != null ? newAvailableFoods : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public FoodRowViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_food_row, parent, false);
        return new FoodRowViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull FoodRowViewHolder holder, int position) {
        MealItem item = items.get(position);
        holder.bind(item);
    }

    @Override
    public int getItemCount() {
        return items != null ? items.size() : 0;
    }

    class FoodRowViewHolder extends RecyclerView.ViewHolder {

        private final ImageView dragHandle;
        private final AutoCompleteTextView actvFoodName;
        private final TextInputEditText etFoodWeight;
        private final ImageButton btnDelete;

        private final TextView textCalories;
        private final TextView textDigCarbs;
        private final TextView textSatFat;
        private final TextView textFat;
        private final TextView textProtein;
        private final TextView textSecondary;

        private final FoodAutocompleteAdapter autocompleteAdapter;
        private MealItem boundItem;
        private boolean isBinding = false;

        @SuppressLint("ClickableViewAccessibility")
        public FoodRowViewHolder(@NonNull View itemView) {
            super(itemView);
            dragHandle = itemView.findViewById(R.id.iv_drag_handle);
            actvFoodName = itemView.findViewById(R.id.actv_food_name);
            etFoodWeight = itemView.findViewById(R.id.et_food_weight);
            btnDelete = itemView.findViewById(R.id.btn_delete_food_row);

            textCalories = itemView.findViewById(R.id.text_row_calories);
            textDigCarbs = itemView.findViewById(R.id.text_row_dig_carbs);
            textSatFat = itemView.findViewById(R.id.text_row_sat_fat);
            textFat = itemView.findViewById(R.id.text_row_fat);
            textProtein = itemView.findViewById(R.id.text_row_protein);
            textSecondary = itemView.findViewById(R.id.text_row_secondary_nutrients);

            autocompleteAdapter = new FoodAutocompleteAdapter(context, availableFoods);
            actvFoodName.setAdapter(autocompleteAdapter);

            actvFoodName.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {}

                @Override
                public void afterTextChanged(Editable s) {
                    if (isBinding || boundItem == null) return;
                    boundItem.setFoodName(s != null ? s.toString().trim() : "");
                }
            });

            actvFoodName.setOnItemClickListener((parent, view, pos, id) -> {
                if (boundItem == null) return;
                FoodItem selectedFood = (FoodItem) parent.getItemAtPosition(pos);
                if (selectedFood != null) {
                    boundItem.setFoodItem(selectedFood);
                    updateNutrientViews(boundItem);
                    if (changeListener != null) {
                        changeListener.onMealItemChanged();
                    }
                }
            });

            actvFoodName.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus && !isBinding && boundItem != null) {
                    String inputName = actvFoodName.getText().toString().trim();
                    if (!inputName.isEmpty()) {
                        FoodItem matched = foodRepository.getFoodByName(inputName);
                        boundItem.setFoodItem(matched);
                        if (matched == null) {
                            boundItem.setFoodName(inputName);
                        }
                    } else {
                        boundItem.setFoodItem(null);
                        boundItem.setFoodName("");
                    }
                    updateNutrientViews(boundItem);
                    if (changeListener != null) {
                        changeListener.onMealItemChanged();
                    }
                }
            });

            // FR & User Flow: Adjusting meal weight will not trigger a change in nutrient
            // roll up until the field loses focus or enter is pressed.
            etFoodWeight.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus && !isBinding && boundItem != null) {
                    applyWeightChange(boundItem);
                }
            });

            etFoodWeight.setOnEditorActionListener((v, actionId, event) -> {
                if (boundItem != null && (actionId == EditorInfo.IME_ACTION_DONE ||
                        (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN))) {
                    applyWeightChange(boundItem);
                    etFoodWeight.clearFocus();
                    return true;
                }
                return false;
            });

            // Delete action
            btnDelete.setOnClickListener(v -> {
                int currentPos = getBindingAdapterPosition();
                if (currentPos != RecyclerView.NO_POSITION && changeListener != null) {
                    changeListener.onMealItemDeleted(currentPos);
                }
            });

            // Instant drag initiation via drag handle (FR 2.12)
            if (dragHandle != null) {
                dragHandle.setOnTouchListener((v, event) -> {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        if (dragStartListener != null) {
                            dragStartListener.onStartDrag(FoodRowViewHolder.this);
                        }
                        return true;
                    }
                    if (action == MotionEvent.ACTION_UP) {
                        v.performClick();
                    }
                    return false;
                });
            }

            // Long-press drag initiation on non-input parts of the card (FR 2.12)
            itemView.setOnLongClickListener(v -> {
                if (dragStartListener != null) {
                    dragStartListener.onStartDrag(FoodRowViewHolder.this);
                    return true;
                }
                return false;
            });
        }

        public void bind(MealItem item) {
            isBinding = true;
            this.boundItem = item;

            autocompleteAdapter.updateData(availableFoods);
            actvFoodName.setText(item.getFoodName() != null ? item.getFoodName() : "", false);

            // Weight input setup
            if (item.getWeight() > 0) {
                if (item.getWeight() == Math.round(item.getWeight())) {
                    etFoodWeight.setText(String.valueOf((long) item.getWeight()));
                } else {
                    etFoodWeight.setText(String.format(Locale.US, "%.1f", item.getWeight()));
                }
            } else {
                etFoodWeight.setText("");
            }

            resetDragVisuals();
            updateNutrientViews(item);
            isBinding = false;
        }

        public void onDragStarted() {
            itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            float density = itemView.getResources().getDisplayMetrics().density;
            if (itemView instanceof MaterialCardView) {
                MaterialCardView card = (MaterialCardView) itemView;
                card.setCardElevation(8f * density);
                card.setStrokeColor(ContextCompat.getColor(context, R.color.clinical_teal));
                card.setStrokeWidth(Math.round(2f * density));
            }
            itemView.setAlpha(0.95f);
            itemView.animate().scaleX(1.02f).scaleY(1.02f).setDuration(120).start();
        }

        public void onDragEnded() {
            itemView.animate().cancel();
            itemView.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120).start();
            resetCardChrome();
        }

        private void resetDragVisuals() {
            itemView.animate().cancel();
            itemView.setScaleX(1.0f);
            itemView.setScaleY(1.0f);
            resetCardChrome();
        }

        private void resetCardChrome() {
            float density = itemView.getResources().getDisplayMetrics().density;
            itemView.setAlpha(1.0f);
            if (itemView instanceof MaterialCardView) {
                MaterialCardView card = (MaterialCardView) itemView;
                card.setCardElevation(1f * density);
                card.setStrokeColor(ContextCompat.getColor(context, R.color.clinical_card_stroke));
                card.setStrokeWidth(Math.round(1f * density));
            }
        }

        private void applyWeightChange(MealItem item) {
            String text = etFoodWeight.getText() != null ? etFoodWeight.getText().toString().trim() : "";
            double weight = 0.0;
            if (!text.isEmpty()) {
                try {
                    weight = Double.parseDouble(text);
                } catch (NumberFormatException ignored) {}
            }
            if (Double.compare(item.getWeight(), weight) != 0) {
                item.setWeight(weight);
                updateNutrientViews(item);
                if (changeListener != null) {
                    changeListener.onMealItemChanged();
                }
            }
        }

        private void updateNutrientViews(MealItem item) {
            NutrientSummary nutrients = item.computeNutrients();
            textCalories.setText(nutrients.getFormattedCalories());
            textDigCarbs.setText("C: " + nutrients.getFormattedDigestableCarbs());
            textSatFat.setText("Sat: " + nutrients.getFormattedSaturatedFat());
            textFat.setText("F: " + nutrients.getFormattedFat());
            textProtein.setText("P: " + nutrients.getFormattedProtein());

            String secondary = String.format(Locale.US,
                    "Fiber: %s • Chol: %s • Carbs: %s • Ω3: %s • Ω6: %s",
                    nutrients.getFormattedFiber(),
                    nutrients.getFormattedCholesterol(),
                    nutrients.getFormattedCarbohydrates(),
                    nutrients.getFormattedOmega3(),
                    nutrients.getFormattedOmega6());
            textSecondary.setText(secondary);
        }
    }
}
