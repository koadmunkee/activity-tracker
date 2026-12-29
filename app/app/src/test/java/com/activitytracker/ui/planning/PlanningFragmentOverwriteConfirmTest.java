package com.activitytracker.ui.planning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.activitytracker.model.FoodItem;
import com.activitytracker.model.MealItem;
import com.activitytracker.model.MealTemplate;
import com.activitytracker.model.PlannedMeal;
import com.activitytracker.model.TemplateItem;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Unit tests for overwrite confirmation behavior when populating a planned meal
 * from the most recently committed meal (FR 2.6) or a template (FR 2.7).
 */
public class PlanningFragmentOverwriteConfirmTest {

    private FoodItem createFood(long id, String name) {
        FoodItem food = new FoodItem();
        food.setId(id);
        food.setName(name);
        food.setReferenceWeight(100.0);
        food.setCalories(200.0);
        food.setProtein(20.0);
        food.setDigestableCarbs(15.0);
        food.setFat(5.0);
        food.setSaturatedFat(1.0);
        return food;
    }

    private MealItem createMealItem(long mealId, long foodId, String name, double weight) {
        FoodItem food = createFood(foodId, name);
        MealItem item = new MealItem(0, mealId, foodId, name, weight);
        item.setFoodItem(food);
        return item;
    }

    private TemplateItem createTemplateItem(long templateId, long foodId, String name, double weight) {
        FoodItem food = createFood(foodId, name);
        TemplateItem item = new TemplateItem(0, templateId, foodId, name, weight);
        item.setFoodItem(food);
        return item;
    }

    @Test
    public void shouldConfirmOverwrite_onlyTrueWhenFoodWeightPairsExist() {
        assertFalse(PlanningFragment.shouldConfirmOverwrite(null));

        PlannedMeal meal = new PlannedMeal();
        meal.setMealName("Breakfast");
        assertFalse(PlanningFragment.shouldConfirmOverwrite(meal));

        // Insulin dose or meal time alone should not trigger food/weight overwrite confirmation
        meal.setStartTime("8:00 AM");
        meal.setInsulinDose(4.5);
        meal.setInsulinTime("7:45 AM");
        assertFalse(PlanningFragment.shouldConfirmOverwrite(meal));

        // Adding a food/weight row triggers confirmation
        meal.addItem(new MealItem());
        assertTrue(PlanningFragment.shouldConfirmOverwrite(meal));

        // Removing all rows resets to no confirmation needed
        meal.removeItem(0);
        assertFalse(PlanningFragment.shouldConfirmOverwrite(meal));

        // Populated food/weight pair triggers confirmation
        meal.addItem(createMealItem(1L, 10L, "Oats", 60.0));
        assertTrue(PlanningFragment.shouldConfirmOverwrite(meal));
    }

    @Test
    public void runWithOverwriteConfirmation_nullMeal_doesNothing() {
        AtomicInteger dialogCount = new AtomicInteger(0);
        AtomicInteger applyCount = new AtomicInteger(0);

        PlanningFragment.runWithOverwriteConfirmation(
                null,
                dialogCount::incrementAndGet,
                applyCount::incrementAndGet
        );

        assertEquals(0, dialogCount.get());
        assertEquals(0, applyCount.get());
    }

    @Test
    public void populateFromLastCommittedMeal_emptyMeal_appliesDirectlyWithoutConfirmation() {
        PlannedMeal targetMeal = new PlannedMeal(10L, null, "Breakfast", 0, "8:15 AM", 0.0, "", "UTC", false, false);

        PlannedMeal lastCommitted = new PlannedMeal(5L, "2026-12-28", "Breakfast", 0, "7:30 AM", 5.5, "7:15 AM", "UTC", true, false);
        lastCommitted.addItem(createMealItem(5L, 1L, "Oats", 60.0));
        lastCommitted.addItem(createMealItem(5L, 2L, "Blueberries", 80.0));

        AtomicBoolean confirmationShown = new AtomicBoolean(false);
        Runnable applyAction = () -> PlanningFragment.copyMealContents(targetMeal, lastCommitted);

        PlanningFragment.runWithOverwriteConfirmation(
                targetMeal,
                () -> confirmationShown.set(true),
                applyAction
        );

        assertFalse(confirmationShown.get());
        assertEquals(2, targetMeal.getItems().size());
        assertEquals("Oats", targetMeal.getItems().get(0).getFoodName());
        assertEquals(60.0, targetMeal.getItems().get(0).getWeight(), 0.001);
        assertEquals(10L, targetMeal.getItems().get(0).getMealId());
        assertEquals("Blueberries", targetMeal.getItems().get(1).getFoodName());
        assertEquals(5.5, targetMeal.getInsulinDose(), 0.001);
        // Existing meal timings remain preserved
        assertEquals("8:15 AM", targetMeal.getStartTime());
    }

    @Test
    public void populateFromLastCommittedMeal_existingPairs_confirmsAndRespectsCancelOrOverwrite() {
        PlannedMeal targetMeal = new PlannedMeal(10L, null, "Lunch", 1, "12:30 PM", 3.0, "12:15 PM", "UTC", false, false);
        targetMeal.addItem(createMealItem(10L, 1L, "Chicken", 150.0));

        PlannedMeal lastCommitted = new PlannedMeal(6L, "2026-12-28", "Lunch", 1, "12:00 PM", 6.0, "11:45 AM", "UTC", true, false);
        lastCommitted.addItem(createMealItem(6L, 2L, "Salmon", 180.0));
        lastCommitted.addItem(createMealItem(6L, 3L, "Rice", 120.0));

        AtomicBoolean confirmationShown = new AtomicBoolean(false);
        Runnable applyAction = () -> PlanningFragment.copyMealContents(targetMeal, lastCommitted);

        // User cancels the confirmation dialog: applyAction is not invoked
        PlanningFragment.runWithOverwriteConfirmation(
                targetMeal,
                () -> confirmationShown.set(true),
                applyAction
        );

        assertTrue(confirmationShown.get());
        assertEquals(1, targetMeal.getItems().size());
        assertEquals("Chicken", targetMeal.getItems().get(0).getFoodName());
        assertEquals(150.0, targetMeal.getItems().get(0).getWeight(), 0.001);
        assertEquals(3.0, targetMeal.getInsulinDose(), 0.001);

        // User confirms the confirmation dialog: applyAction overwrites existing pairs and insulin dose
        confirmationShown.set(false);
        PlanningFragment.runWithOverwriteConfirmation(
                targetMeal,
                () -> {
                    confirmationShown.set(true);
                    applyAction.run();
                },
                applyAction
        );

        assertTrue(confirmationShown.get());
        assertEquals(2, targetMeal.getItems().size());
        assertEquals("Salmon", targetMeal.getItems().get(0).getFoodName());
        assertEquals(180.0, targetMeal.getItems().get(0).getWeight(), 0.001);
        assertEquals(10L, targetMeal.getItems().get(0).getMealId());
        assertEquals("Rice", targetMeal.getItems().get(1).getFoodName());
        assertEquals(6.0, targetMeal.getInsulinDose(), 0.001);
        assertEquals("12:30 PM", targetMeal.getStartTime());
    }

    @Test
    public void populateFromTemplate_emptyMeal_appliesDirectlyWithoutConfirmation() {
        PlannedMeal targetMeal = new PlannedMeal(20L, null, "Snack", 3, "", 0.0, "", "UTC", false, true);

        MealTemplate template = new MealTemplate(100L, "Post Workout", 2.5);
        template.addItem(createTemplateItem(100L, 4L, "Whey Protein", 30.0));
        template.addItem(createTemplateItem(100L, 5L, "Banana", 110.0));

        AtomicBoolean confirmationShown = new AtomicBoolean(false);
        Runnable applyAction = () -> PlanningFragment.copyTemplateContents(targetMeal, template);

        PlanningFragment.runWithOverwriteConfirmation(
                targetMeal,
                () -> confirmationShown.set(true),
                applyAction
        );

        assertFalse(confirmationShown.get());
        assertEquals(2, targetMeal.getItems().size());
        assertEquals("Whey Protein", targetMeal.getItems().get(0).getFoodName());
        assertEquals(30.0, targetMeal.getItems().get(0).getWeight(), 0.001);
        assertEquals(20L, targetMeal.getItems().get(0).getMealId());
        assertEquals("Banana", targetMeal.getItems().get(1).getFoodName());
        assertEquals(2.5, targetMeal.getInsulinDose(), 0.001);
    }

    @Test
    public void populateFromTemplate_existingPairs_confirmsAndRespectsCancelOrOverwrite() {
        PlannedMeal targetMeal = new PlannedMeal(21L, null, "Dinner", 2, "6:30 PM", 4.0, "6:15 PM", "UTC", false, false);
        targetMeal.addItem(createMealItem(21L, 7L, "Steak", 200.0));

        MealTemplate template = new MealTemplate(101L, "Light Dinner", 2.0);
        template.addItem(createTemplateItem(101L, 8L, "Tofu", 140.0));
        template.addItem(createTemplateItem(101L, 9L, "Broccoli", 100.0));

        AtomicBoolean confirmationShown = new AtomicBoolean(false);
        Runnable applyAction = () -> PlanningFragment.copyTemplateContents(targetMeal, template);

        // User cancels overwrite confirmation
        PlanningFragment.runWithOverwriteConfirmation(
                targetMeal,
                () -> confirmationShown.set(true),
                applyAction
        );

        assertTrue(confirmationShown.get());
        assertEquals(1, targetMeal.getItems().size());
        assertEquals("Steak", targetMeal.getItems().get(0).getFoodName());
        assertEquals(200.0, targetMeal.getItems().get(0).getWeight(), 0.001);
        assertEquals(4.0, targetMeal.getInsulinDose(), 0.001);

        // User confirms overwrite confirmation
        confirmationShown.set(false);
        PlanningFragment.runWithOverwriteConfirmation(
                targetMeal,
                () -> {
                    confirmationShown.set(true);
                    applyAction.run();
                },
                applyAction
        );

        assertTrue(confirmationShown.get());
        assertEquals(2, targetMeal.getItems().size());
        assertEquals("Tofu", targetMeal.getItems().get(0).getFoodName());
        assertEquals(140.0, targetMeal.getItems().get(0).getWeight(), 0.001);
        assertEquals(21L, targetMeal.getItems().get(0).getMealId());
        assertEquals("Broccoli", targetMeal.getItems().get(1).getFoodName());
        assertEquals(2.0, targetMeal.getInsulinDose(), 0.001);
        assertEquals("6:30 PM", targetMeal.getStartTime());
    }
}
