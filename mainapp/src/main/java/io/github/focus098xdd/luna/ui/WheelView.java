package io.github.focus098xdd.luna.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;

/** An iOS picker wheel: a column of values that stops with one in the middle. */
@SuppressLint("ViewConstructor") // only made in code
public final class WheelView extends RecyclerView {
    private static final int ROWS = 5;
    private static final float ROW_DP = 36f;

    private final int rowHeight;
    private int offset;

    public WheelView(Context context, SettingsUi ui, String[] values, int selected) {
        super(context);
        rowHeight = ui.dp(ROW_DP);
        offset = selected * rowHeight;
        setLayoutManager(new LinearLayoutManager(context));
        setPadding(0, rowHeight * (ROWS / 2), 0, rowHeight * (ROWS / 2)); // the ends reach the middle too
        setClipToPadding(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setAdapter(new Adapter<ViewHolder>() {
            @NonNull @Override public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                TextView row = ui.label("", 21, context.getColor(R.color.menu_text), false);
                row.setGravity(Gravity.CENTER);
                row.setLayoutParams(new LayoutParams(-1, rowHeight));
                return new ViewHolder(row) { };
            }

            @Override public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
                TextView row = (TextView) holder.itemView;
                row.setText(values[position]);
                row.setOnClickListener(view -> smoothScrollBy(0, position * rowHeight - offset));
            }

            @Override public int getItemCount() {
                return values.length;
            }
        });
        new LinearSnapHelper().attachToRecyclerView(this);
        ((LinearLayoutManager) getLayoutManager()).scrollToPositionWithOffset(selected, 0);
        addOnScrollListener(new OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                offset += dy;
                fade();
            }
        });
        addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> fade());
    }

    /** The height it is made for. */
    public int wheelHeight() {
        return rowHeight * ROWS;
    }

    /** The value in the middle. */
    public int selected() {
        return Math.max(0, Math.min(getAdapter().getItemCount() - 1, Math.round(offset / (float) rowHeight)));
    }

    /** Values fade away from the middle. */
    private void fade() {
        for (int i = 0; i < getChildCount(); i++) {
            float middle = (getChildAt(i).getTop() + getChildAt(i).getBottom()) / 2f;
            float rows = Math.abs(middle - getHeight() / 2f) / rowHeight;
            getChildAt(i).setAlpha(Math.max(0.15f, 1 - rows * 0.4f));
        }
    }
}
