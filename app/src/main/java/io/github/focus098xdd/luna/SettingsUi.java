package io.github.focus098xdd.luna;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Builds iOS Settings pieces in code: large and navigation titles, section headers and
 * footers, grouped rounded cards with inset hairline separators, and rows (navigation rows
 * with coloured icon tiles and chevrons, value rows, switches, checkmarks, and blue
 * or red action rows). Colours come from R.color.settings_* (light / dark theme).
 */
final class SettingsUi {
    static final float H_MARGIN_DP = 20f;
    private static final float ROW_MIN_HEIGHT_DP = 44f;
    private static final float ROW_PADDING_DP = 16f;
    private static final float TILE_DP = 29f;
    private static final float CARD_RADIUS_DP = 10f;

    private final Context context;
    private final float density;
    private final Typeface regular;
    private final Typeface bold;
    final int background;
    final int cell;
    final int cellPressed;
    final int separator;
    final int text;
    final int secondary;
    final int accent;
    final int destructive;
    final int selectedText;

    SettingsUi(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        Typeface inter = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? context.getResources().getFont(R.font.inter) : Typeface.DEFAULT;
        regular = Typeface.create(inter, Typeface.NORMAL);
        bold = Typeface.create(inter, Typeface.BOLD);
        background = context.getColor(R.color.settings_background);
        cell = context.getColor(R.color.settings_cell);
        cellPressed = context.getColor(R.color.settings_cell_pressed);
        separator = context.getColor(R.color.settings_separator);
        text = context.getColor(R.color.settings_text);
        secondary = context.getColor(R.color.settings_secondary);
        accent = context.getColor(R.color.settings_accent);
        destructive = context.getColor(R.color.settings_destructive);
        selectedText = context.getColor(R.color.settings_selected_text);
    }

    int dp(float value) {
        return Math.round(value * density);
    }

    // ---- Text ----

    TextView label(CharSequence value, float sizeSp, int color, boolean isBold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(isBold ? bold : regular);
        view.setIncludeFontPadding(false);
        return view;
    }

    /** "Settings" at the top of the sidebar (34sp bold). */
    TextView largeTitle(CharSequence value) {
        TextView title = label(value, 34, text, true);
        title.setPadding(dp(H_MARGIN_DP), dp(28), dp(H_MARGIN_DP), dp(12));
        return title;
    }

    /** The centred title above a detail page (17sp bold). */
    TextView navTitle(CharSequence value) {
        TextView title = label(value, 17, text, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(18), 0, dp(18));
        return title;
    }

    /** Small grey uppercase text above a group. */
    TextView header(CharSequence value) {
        TextView header = label(value.toString().toUpperCase(), 13, secondary, false);
        header.setPadding(dp(H_MARGIN_DP + ROW_PADDING_DP), dp(22), dp(H_MARGIN_DP), dp(7));
        return header;
    }

    /** Small grey explanation below a group. */
    TextView footer(CharSequence value) {
        TextView footer = label(value, 13, secondary, false);
        footer.setLineSpacing(0, 1.2f);
        footer.setPadding(dp(H_MARGIN_DP + ROW_PADDING_DP), dp(7), dp(H_MARGIN_DP + ROW_PADDING_DP), 0);
        return footer;
    }

    // ---- Groups ----

    /** A rounded card that holds rows; add it to a vertical page with {@link #groupParams()}. */
    LinearLayout group() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(cell);
        shape.setCornerRadius(dp(CARD_RADIUS_DP));
        group.setBackground(shape);
        group.setClipToOutline(true); // row highlights follow the corners
        return group;
    }

    LinearLayout.LayoutParams groupParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(H_MARGIN_DP);
        params.rightMargin = dp(H_MARGIN_DP);
        return params;
    }

    /** Adds a row, with a hairline separator inset {@code insetDp} from the left if not first. */
    void addRow(LinearLayout group, View row, float insetDp) {
        if (group.getChildCount() > 0) {
            View line = new View(context);
            line.setBackgroundColor(separator);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.33f)));
            params.leftMargin = dp(insetDp);
            group.addView(line, params);
        }
        group.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Separator inset for rows with an icon tile (past the tile) or without one. */
    static float inset(boolean withTile) {
        return withTile ? ROW_PADDING_DP + TILE_DP + 12 : ROW_PADDING_DP;
    }

    // ---- Rows ----

    /** A white glyph on an iOS-style coloured rounded tile. */
    View tile(int iconRes, int color) {
        ImageView tile = new ImageView(context);
        tile.setImageResource(iconRes);
        tile.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        int pad = dp(5);
        tile.setPadding(pad, pad, pad, pad);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(7));
        tile.setBackground(shape);
        return tile;
    }

    LinearLayout baseRow(Runnable onClick) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(ROW_MIN_HEIGHT_DP));
        row.setPadding(dp(ROW_PADDING_DP), dp(4), dp(ROW_PADDING_DP), dp(4));
        if (onClick != null) {
            row.setBackground(rowHighlight());
            row.setOnClickListener(view -> onClick.run());
        }
        return row;
    }

    /** The grey pressed-state background of a tappable row. */
    StateListDrawable rowHighlight() {
        StateListDrawable highlight = new StateListDrawable();
        highlight.addState(new int[] { android.R.attr.state_pressed }, new ColorDrawable(cellPressed));
        highlight.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        return highlight;
    }

    void addTile(LinearLayout row, int iconRes, int tileColor) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(TILE_DP), dp(TILE_DP));
        params.setMarginEnd(dp(12));
        row.addView(tile(iconRes, tileColor), params);
    }

    TextView addTitle(LinearLayout row, CharSequence title, int color) {
        TextView view = label(title, 17, color, false);
        view.setMaxLines(1);
        row.addView(view, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return view;
    }

    TextView addValue(LinearLayout row, CharSequence value) {
        TextView view = label(value, 17, secondary, false);
        view.setMaxLines(1);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(dp(8));
        row.addView(view, params);
        return view;
    }

    void addChevron(LinearLayout row) {
        ImageView chevron = new ImageView(context);
        chevron.setImageResource(R.drawable.ic_settings_chevron);
        chevron.setImageTintList(ColorStateList.valueOf(secondary));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(14), dp(14));
        params.setMarginStart(dp(8));
        row.addView(chevron, params);
    }

    /** Icon tile (optional, iconRes 0 = none), title, grey value, chevron if tappable. */
    View row(int iconRes, int tileColor, CharSequence title, CharSequence value, Runnable onClick) {
        LinearLayout row = baseRow(onClick);
        if (iconRes != 0) addTile(row, iconRes, tileColor);
        addTitle(row, title, text);
        if (value != null) addValue(row, value);
        if (onClick != null) addChevron(row);
        return row;
    }

    /** A centred-left blue (or red) text row, like iOS's action rows. */
    View actionRow(CharSequence title, boolean isDestructive, Runnable onClick) {
        LinearLayout row = baseRow(onClick);
        addTitle(row, title, isDestructive ? destructive : accent);
        return row;
    }

    View switchRow(int iconRes, int tileColor, CharSequence title, boolean on, IosSwitch.Listener listener) {
        LinearLayout row = baseRow(null);
        if (iconRes != 0) addTile(row, iconRes, tileColor);
        addTitle(row, title, text);
        IosSwitch toggle = new IosSwitch(context);
        toggle.setOn(on, false);
        toggle.setListener(listener);
        row.addView(toggle);
        return row;
    }

    /** A row with a blue checkmark on the right while {@code checked}. */
    View checkRow(CharSequence title, boolean checked, Runnable onClick) {
        LinearLayout row = baseRow(onClick);
        addTitle(row, title, text);
        ImageView check = new ImageView(context);
        if (checked) {
            check.setImageResource(R.drawable.ic_menu_check);
            check.setImageTintList(ColorStateList.valueOf(accent));
        }
        row.addView(check, new LinearLayout.LayoutParams(dp(20), dp(20)));
        row.setSelected(checked);
        return row;
    }
}
