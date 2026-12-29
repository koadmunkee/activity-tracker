package com.activitytracker.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.activitytracker.sync.MealTsvFormatter;

import org.junit.Test;

public class PlannedMealReorderTest {

    private MealItem createMealItem(long id, String name, double weight, double calories, double protein) {
        FoodItem food = new FoodItem();
        food.setId(id);
        food.setName(name);
        food.setReferenceWeight(100.0);
        food.setCalories(calories);
        food.setProtein(protein);
        food.setDigestableCarbs(10.0);
        food.setFat(5.0);
        food.setSaturatedFat(1.0);
        food.setFiber(2.0);
        food.setCholesterol(15.0);
        food.setCarbohydrates(12.0);
        food.setOmega3(0.5);
        food.setOmega6(1.5);

        MealItem item = new MealItem(id, 1L, id, name, weight);
        item.setFoodItem(food);
        return item;
    }

    private PlannedMeal createFourItemMeal() {
        PlannedMeal meal = new PlannedMeal();
        meal.setMealName("Breakfast");
        meal.addItem(createMealItem(1L, "Oats", 60.0, 380.0, 13.0));
        meal.addItem(createMealItem(2L, "Whey Protein", 30.0, 400.0, 80.0));
        meal.addItem(createMealItem(3L, "Blueberries", 80.0, 57.0, 0.7));
        meal.addItem(createMealItem(4L, "Almonds", 15.0, 579.0, 21.0));
        return meal;
    }

    @Test
    public void moveItem_adjacentDownAndUp_reordersPairs() {
        PlannedMeal meal = createFourItemMeal();

        assertTrue(meal.moveItem(0, 1));
        assertEquals("Whey Protein", meal.getItems().get(0).getFoodName());
        assertEquals("Oats", meal.getItems().get(1).getFoodName());
        assertEquals("Blueberries", meal.getItems().get(2).getFoodName());
        assertEquals("Almonds", meal.getItems().get(3).getFoodName());

        assertTrue(meal.moveItem(3, 2));
        assertEquals("Whey Protein", meal.getItems().get(0).getFoodName());
        assertEquals("Oats", meal.getItems().get(1).getFoodName());
        assertEquals("Almonds", meal.getItems().get(2).getFoodName());
        assertEquals("Blueberries", meal.getItems().get(3).getFoodName());
    }

    @Test
    public void moveItem_acrossMultipleRows_shiftsInterveningItems() {
        PlannedMeal meal = createFourItemMeal();

        // Move first item to last position
        assertTrue(meal.moveItem(0, 3));
        assertEquals("Whey Protein", meal.getItems().get(0).getFoodName());
        assertEquals("Blueberries", meal.getItems().get(1).getFoodName());
        assertEquals("Almonds", meal.getItems().get(2).getFoodName());
        assertEquals("Oats", meal.getItems().get(3).getFoodName());

        // Move last item back to index 1
        assertTrue(meal.moveItem(3, 1));
        assertEquals("Whey Protein", meal.getItems().get(0).getFoodName());
        assertEquals("Oats", meal.getItems().get(1).getFoodName());
        assertEquals("Blueberries", meal.getItems().get(2).getFoodName());
        assertEquals("Almonds", meal.getItems().get(3).getFoodName());
    }

    @Test
    public void moveItem_sameOrOutOfBoundsIndices_returnsFalseAndPreservesOrder() {
        PlannedMeal meal = createFourItemMeal();

        assertFalse(meal.moveItem(1, 1));
        assertFalse(meal.moveItem(-1, 2));
        assertFalse(meal.moveItem(0, -1));
        assertFalse(meal.moveItem(4, 1));
        assertFalse(meal.moveItem(1, 4));

        assertEquals("Oats", meal.getItems().get(0).getFoodName());
        assertEquals("Whey Protein", meal.getItems().get(1).getFoodName());
        assertEquals("Blueberries", meal.getItems().get(2).getFoodName());
        assertEquals("Almonds", meal.getItems().get(3).getFoodName());

        PlannedMeal emptyMeal = new PlannedMeal();
        assertFalse(emptyMeal.moveItem(0, 0));
        assertFalse(emptyMeal.moveItem(0, 1));
    }

    @Test
    public void moveItem_preservesNutrientTotalsAndUpdatesTsvDescriptionOrder() {
        PlannedMeal meal = createFourItemMeal();
        NutrientSummary before = meal.getNutrientSummary();

        assertTrue(meal.moveItem(3, 0)); // Move Almonds to top
        assertTrue(meal.moveItem(2, 3)); // Move Whey Protein to bottom

        NutrientSummary after = meal.getNutrientSummary();
        assertEquals(before.getCalories(), after.getCalories(), 0.001);
        assertEquals(before.getDigestableCarbs(), after.getDigestableCarbs(), 0.001);
        assertEquals(before.getProtein(), after.getProtein(), 0.001);
        assertEquals(before.getFat(), after.getFat(), 0.001);
        assertEquals(before.getSaturatedFat(), after.getSaturatedFat(), 0.001);
        assertEquals(before.getFiber(), after.getFiber(), 0.001);
        assertEquals(before.getCholesterol(), after.getCholesterol(), 0.001);
        assertEquals(before.getCarbohydrates(), after.getCarbohydrates(), 0.001);
        assertEquals(before.getOmega3(), after.getOmega3(), 0.001);
        assertEquals(before.getOmega6(), after.getOmega6(), 0.001);

        String description = MealTsvFormatter.formatDescription(meal.getItems());
        assertEquals("15 Almonds;60 Oats;80 Blueberries;30 Whey Protein;", description);
    }
}
