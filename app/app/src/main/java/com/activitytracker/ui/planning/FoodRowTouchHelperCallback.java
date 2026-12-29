package com.activitytracker.ui.planning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

/**
 * ItemTouchHelper.Callback enabling vertical drag-and-drop reordering of food & weight rows
 * in the planning view (FR 2.12).
 */
public class FoodRowTouchHelperCallback extends ItemTouchHelper.Callback {

    public interface DragActionListener {
        boolean onMoveItem(int fromPosition, int toPosition);
        void onReorderFinished();
    }

    private final DragActionListener listener;
    private boolean hasMovedDuringDrag = false;

    public FoodRowTouchHelperCallback(@NonNull DragActionListener listener) {
        this.listener = listener;
    }

    @Override
    public boolean isLongPressDragEnabled() {
        // Dragging is initiated explicitly via the drag handle (instant on touch)
        // and via long-press on non-input areas of the food row card so text editing
        // long-presses inside EditText fields remain unaffected.
        return false;
    }

    @Override
    public boolean isItemViewSwipeEnabled() {
        return false;
    }

    @Override
    public int getMovementFlags(@NonNull RecyclerView recyclerView,
                                @NonNull RecyclerView.ViewHolder viewHolder) {
        if (!(viewHolder instanceof FoodRowAdapter.FoodRowViewHolder)) {
            return makeMovementFlags(0, 0);
        }
        int dragFlags = ItemTouchHelper.UP | ItemTouchHelper.DOWN;
        return makeMovementFlags(dragFlags, 0);
    }

    @Override
    public boolean canDropOver(@NonNull RecyclerView recyclerView,
                               @NonNull RecyclerView.ViewHolder current,
                               @NonNull RecyclerView.ViewHolder target) {
        return current instanceof FoodRowAdapter.FoodRowViewHolder
                && target instanceof FoodRowAdapter.FoodRowViewHolder;
    }

    @Override
    public boolean onMove(@NonNull RecyclerView recyclerView,
                          @NonNull RecyclerView.ViewHolder viewHolder,
                          @NonNull RecyclerView.ViewHolder target) {
        if (!(viewHolder instanceof FoodRowAdapter.FoodRowViewHolder)
                || !(target instanceof FoodRowAdapter.FoodRowViewHolder)) {
            return false;
        }
        int fromPosition = viewHolder.getBindingAdapterPosition();
        int toPosition = target.getBindingAdapterPosition();
        if (fromPosition == RecyclerView.NO_POSITION || toPosition == RecyclerView.NO_POSITION) {
            return false;
        }
        return handleMove(fromPosition, toPosition);
    }

    @Override
    public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
        // Swipe actions are disabled.
    }

    @Override
    public void onSelectedChanged(@Nullable RecyclerView.ViewHolder viewHolder, int actionState) {
        super.onSelectedChanged(viewHolder, actionState);
        if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
            handleDragStarted();
            if (viewHolder instanceof FoodRowAdapter.FoodRowViewHolder) {
                ((FoodRowAdapter.FoodRowViewHolder) viewHolder).onDragStarted();
            }
        } else if (actionState == ItemTouchHelper.ACTION_STATE_IDLE) {
            handleDragEnded();
        }
    }

    @Override
    public void clearView(@NonNull RecyclerView recyclerView,
                          @NonNull RecyclerView.ViewHolder viewHolder) {
        super.clearView(recyclerView, viewHolder);
        if (viewHolder instanceof FoodRowAdapter.FoodRowViewHolder) {
            ((FoodRowAdapter.FoodRowViewHolder) viewHolder).onDragEnded();
        }
        handleDragEnded();
    }

    void handleDragStarted() {
        hasMovedDuringDrag = false;
    }

    boolean handleMove(int fromPosition, int toPosition) {
        boolean moved = listener.onMoveItem(fromPosition, toPosition);
        if (moved) {
            hasMovedDuringDrag = true;
        }
        return moved;
    }

    void handleDragEnded() {
        if (hasMovedDuringDrag) {
            hasMovedDuringDrag = false;
            listener.onReorderFinished();
        }
    }
}
