package com.activitytracker.ui.planning;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Single-item adapter wrapping the scrollable planning controls header (timings, insulin,
 * time zone, action buttons, and empty state) for use inside a ConcatAdapter alongside
 * {@link FoodRowAdapter}.
 */
public class PlanningHeaderAdapter extends RecyclerView.Adapter<PlanningHeaderAdapter.HeaderViewHolder> {

    private final View headerView;

    public PlanningHeaderAdapter(@NonNull View headerView) {
        this.headerView = headerView;
    }

    @NonNull
    @Override
    public HeaderViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (headerView.getParent() instanceof ViewGroup) {
            ((ViewGroup) headerView.getParent()).removeView(headerView);
        }
        return new HeaderViewHolder(headerView);
    }

    @Override
    public void onBindViewHolder(@NonNull HeaderViewHolder holder, int position) {
        // Header view state is directly managed by PlanningFragment.
    }

    @Override
    public int getItemCount() {
        return 1;
    }

    static class HeaderViewHolder extends RecyclerView.ViewHolder {
        HeaderViewHolder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
