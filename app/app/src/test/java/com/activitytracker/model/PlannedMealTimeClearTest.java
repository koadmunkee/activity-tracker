package com.activitytracker.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.activitytracker.sync.MealTsvFormatter;

import org.junit.Test;

public class PlannedMealTimeClearTest {

    @Test
    public void clearingStartTime_resetsToEmptyAndUpdatesValidation() {
        PlannedMeal meal = new PlannedMeal();
        meal.setMealName("Breakfast");
        meal.setStartTime("8:30 AM");
        assertEquals("8:30 AM", meal.getStartTime());
        assertFalse(meal.hasMissingMealTime());

        // Clear start time when meal has no food -> still valid to commit
        meal.setStartTime("");
        assertEquals("", meal.getStartTime());
        assertFalse(meal.hasMissingMealTime());
        assertTrue(meal.isValidForCommit());

        // Clear start time when meal has food -> flagged as missing meal time (FR 2.10)
        FoodItem oats = new FoodItem();
        oats.setId(1);
        oats.setName("Oats");
        oats.setReferenceWeight(100);
        MealItem item = new MealItem(1, 1, 1, "Oats", 50);
        item.setFoodItem(oats);
        meal.addItem(item);

        assertTrue(meal.hasMissingMealTime());
        assertFalse(meal.isValidForCommit());

        // Passing null also clears cleanly to empty string
        meal.setStartTime(null);
        assertEquals("", meal.getStartTime());
    }

    @Test
    public void clearingInsulinTime_resetsToEmptyAndUpdatesValidation() {
        PlannedMeal meal = new PlannedMeal();
        meal.setMealName("Lunch");
        meal.setStartTime("12:30 PM");
        meal.setInsulinDose(4.0);
        meal.setInsulinTime("12:15 PM");
        assertTrue(meal.isValidForCommit());

        // Clear insulin time while insulin dose > 0 -> flagged as missing insulin time (FR 2.11)
        meal.setInsulinTime("");
        assertEquals("", meal.getInsulinTime());
        assertTrue(meal.hasMissingInsulinTime());
        assertFalse(meal.isValidForCommit());

        // Zero insulin dose with cleared insulin time -> valid to commit
        meal.setInsulinDose(0.0);
        assertFalse(meal.hasMissingInsulinTime());
        assertTrue(meal.isValidForCommit());

        // Passing null also clears cleanly to empty string
        meal.setInsulinTime(null);
        assertEquals("", meal.getInsulinTime());
    }

    @Test
    public void tsvFormatter_outputsEmptyColumnsForClearedTimes() {
        PlannedMeal meal = new PlannedMeal();
        meal.setDate("2026-12-25");
        meal.setMealName("Dinner");
        meal.setStartTime("6:00 PM");
        meal.setInsulinDose(0.0);
        meal.setInsulinTime("");
        meal.setTimeZone("America/Los_Angeles");

        FoodItem chicken = new FoodItem();
        chicken.setId(2);
        chicken.setName("Chicken");
        chicken.setReferenceWeight(100);
        MealItem item = new MealItem(2, 1, 2, "Chicken", 150);
        item.setFoodItem(chicken);
        meal.addItem(item);

        String row = MealTsvFormatter.formatMealRow(meal);
        String[] cols = row.split("\t", -1);
        assertEquals(14, cols.length);
        assertEquals("6:00 PM", cols[1]);
        assertEquals("", cols[12]);
        assertEquals("America/Los_Angeles", cols[13]);
    }
}
