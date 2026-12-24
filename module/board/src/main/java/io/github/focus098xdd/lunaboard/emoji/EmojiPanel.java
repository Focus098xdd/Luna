package io.github.focus098xdd.lunaboard.emoji;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.focus098xdd.lunaboard.keyboard.KeyIcons;
import io.github.focus098xdd.lunaboard.keyboard.KeyboardTheme;

/**
 * The emoji keyboard that replaces the keys: a scrolling grid of emoji, and a bottom row with
 * "ABC" (back to the keys), one tab per category and delete.
 */
public final class EmojiPanel extends LinearLayout {
    /** Receives what the user does in the panel. */
    public interface Listener {
        /** An emoji was tapped. */
        void onEmoji(String emoji);

        /** The delete button. */
        void onEmojiDelete();

        /** "ABC": go back to the keys. */
        void onEmojiClose();
    }

    /** The delete icon, drawn like the delete key's. */
    private static final class DeleteView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        /** A delete icon; the panel sets its colour. */
        DeleteView(Context context) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.7f * context.getResources().getDisplayMetrics().density);
        }

        /** Draws the icon centred. */
        @Override protected void onDraw(Canvas canvas) {
            KeyIcons.delete(canvas, getWidth() / 2f, getHeight() / 2f, getHeight() * 0.2f, paint);
        }
    }

    private final float density;
    private final GridView grid;
    private final LinearLayout tabs;
    private final TextView close;
    private final DeleteView delete;
    private final TextView[] tabViews = new TextView[EmojiCatalog.TABS.length];
    private KeyboardTheme theme = KeyboardTheme.of(false);
    private Listener listener;
    private String[] emoji = EmojiCatalog.group(0);
    private int category;

    private final BaseAdapter adapter = new BaseAdapter() {
        /** Number of emoji in the category shown. */
        @Override public int getCount() {
            return emoji.length;
        }

        /** The emoji at {@code position}. */
        @Override public Object getItem(int position) {
            return emoji[position];
        }

        /** Positions are their own ids. */
        @Override public long getItemId(int position) {
            return position;
        }

        /** One emoji cell, reused while scrolling. */
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            TextView cell = convertView instanceof TextView ? (TextView) convertView : new TextView(getContext());
            if (convertView == null) {
                cell.setGravity(Gravity.CENTER);
                cell.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 27f);
                cell.setTextColor(0xFF000000);
                cell.setLayoutParams(new GridView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.round(48f * density)));
            }
            cell.setText(emoji[position]);
            return cell;
        }
    };

    /** An emoji panel showing the first category. */
    public EmojiPanel(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setClickable(true);

        grid = new GridView(context);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Math.round(48f * density));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalScrollBarEnabled(false);
        grid.setSelector(new GradientDrawable());
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (listener != null) listener.onEmoji(emoji[position]);
        });
        int side = Math.round(6f * density);
        grid.setPadding(side, side, side, 0);
        grid.setClipToPadding(false);
        addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        tabs = new LinearLayout(context);
        tabs.setOrientation(HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(side, 0, side, 0);
        addView(tabs, new LayoutParams(LayoutParams.MATCH_PARENT, Math.round(46f * density)));

        close = new TextView(context);
        close.setText("ABC");
        close.setGravity(Gravity.CENTER);
        close.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f);
        close.setTypeface(KeyboardTheme.typeface(context));
        close.setOnClickListener(view -> {
            if (listener != null) listener.onEmojiClose();
        });
        tabs.addView(close, new LayoutParams(Math.round(56f * density), LayoutParams.MATCH_PARENT));

        for (int i = 0; i < tabViews.length; i++) {
            int index = i;
            TextView tab = new TextView(context);
            tab.setText(EmojiCatalog.TABS[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19f);
            tab.setTextColor(0xFF000000);
            tab.setOnClickListener(view -> showCategory(index));
            tabViews[i] = tab;
            LayoutParams params = new LayoutParams(0, Math.round(36f * density), 1f);
            tabs.addView(tab, params);
        }

        delete = new DeleteView(context);
        delete.setOnClickListener(view -> {
            if (listener != null) listener.onEmojiDelete();
        });
        tabs.addView(delete, new LayoutParams(Math.round(56f * density), LayoutParams.MATCH_PARENT));
        setTheme(theme);
    }

    /** Who receives the panel's taps. */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Switches between the light and dark palette. */
    public void setTheme(KeyboardTheme theme) {
        this.theme = theme;
        setBackgroundColor(theme.background);
        close.setTextColor(theme.text);
        delete.paint.setColor(theme.text);
        delete.invalidate();
        markTabs();
    }

    /** Shows the emoji of category {@code index}, scrolled to the top. */
    private void showCategory(int index) {
        category = index;
        emoji = EmojiCatalog.group(index);
        adapter.notifyDataSetChanged();
        grid.setSelection(0);
        markTabs();
    }

    /** Gives the selected category's tab a rounded highlight. */
    private void markTabs() {
        for (int i = 0; i < tabViews.length; i++) {
            if (i == category) {
                GradientDrawable highlight = new GradientDrawable();
                highlight.setColor(theme.function);
                highlight.setCornerRadius(8f * density);
                tabViews[i].setBackground(highlight);
            } else {
                tabViews[i].setBackground(null);
            }
        }
    }
}
