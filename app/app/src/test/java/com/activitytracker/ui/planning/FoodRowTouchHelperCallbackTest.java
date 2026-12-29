package com.activitytracker.ui.planning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.activitytracker.model.MealItem;
import com.activitytracker.model.PlannedMeal;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

public class FoodRowTouchHelperCallbackTest {

    @Test
    public void callbackConfig_disablesImplicitLongPressAndSwipe() {
        FoodRowTouchHelperCallback callback = new FoodRowTouchHelperCallback(
                new FoodRowTouchHelperCallback.DragActionListener() {
                    @Override
                    public boolean onMoveItem(int fromPosition, int toPosition) {
                        return false;
                    }

                    @Override
                    public void onReorderFinished() {}
                }
        );

        assertFalse(callback.isLongPressDragEnabled());
        assertFalse(callback.isItemViewSwipeEnabled());
    }

    @Test
    public void dragSession_coalescesMultipleMovesIntoSinglePersistOnEnd() {
        PlannedMeal meal = new PlannedMeal();
        meal.addItem(new MealItem("Oats", 60));
        meal.addItem(new MealItem("Protein", 30));
        meal.addItem(new MealItem("Berries", 80));

        AtomicInteger saveCount = new AtomicInteger(0);
        FoodRowTouchHelperCallback callback = new FoodRowTouchHelperCallback(
                new FoodRowTouchHelperCallback.DragActionListener() {
                    @Override
                    public boolean onMoveItem(int fromPosition, int toPosition) {
                        return meal.moveItem(fromPosition, toPosition);
                    }

                    @Override
                    public void onReorderFinished() {
                        saveCount.incrementAndGet();
                    }
                }
        );

        // Drag row 0 down past row 1 and row 2
        callback.handleDragStarted();
        assertTrue(callback.handleMove(0, 1));
        assertTrue(callback.handleMove(1, 2));
        assertEquals(0, saveCount.get());

        // Ending drag (both ACTION_STATE_IDLE and clearView) persists exactly once
        callback.handleDragEnded();
        callback.handleDragEnded();
        assertEquals(1, saveCount.get());

        assertEquals("Protein", meal.getItems().get(0).getFoodName());
        assertEquals("Berries", meal.getItems().get(1).getFoodName());
        assertEquals("Oats", meal.getItems().get(2).getFoodName());

        // Second drag session without any move does not trigger persistence
        callback.handleDragStarted();
        callback.handleDragEnded();
        assertEquals(1, saveCount.get());

        // Third drag session with invalid move does not trigger persistence
        callback.handleDragStarted();
        assertFalse(callback.handleMove(2, 2));
        callback.handleDragEnded();
        assertEquals(1, saveCount.get());

        // Fourth drag session moving item back up triggers a second persistence
        callback.handleDragStarted();
        assertTrue(callback.handleMove(2, 1));
        callback.handleDragEnded();
        assertEquals(2, saveCount.get());
        assertEquals("Oats", meal.getItems().get(1).getFoodName());
    }
}
