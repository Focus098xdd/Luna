package io.github.focus098xdd.luna.link;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.ui.AppWindow;
import io.github.focus098xdd.luna.ui.IosSwitch;
import io.github.focus098xdd.luna.ui.LunaTheme;

/** The look of LunaConnect's pages: a quiet page, a red wordmark, square-ish white cards and plain rows. */
final class LinkUi {
    static final int RED = 0xFFE31937;
    static final int ORANGE = 0xFFFF9500;
    static final int BLUE = 0xFF0A84FF;
    static final int GREEN = 0xFF1DB954;
    private static final float MAX_WIDTH_DP = 560f;

    private final Activity activity;
    private final SettingsUi base;
    final boolean dark;
    final int page;
    final int card;
    final int line;
    final int text;
    final int secondary;

    LinkUi(Activity activity) {
        this.activity = activity;
        base = new SettingsUi(activity);
        dark = LunaTheme.isDark(activity);
        page = dark ? 0xFF1C1C1E : 0xFFF2ECEB;
        card = dark ? 0xFF2F2F31 : 0xFFFFFFFF;
        line = dark ? 0xFF1C1C1E : 0xFFF2ECEB;
        text = dark ? 0xFFFFFFFF : 0xFF1B1B1D;
        secondary = dark ? 0xFF9A9A9E : 0xFF75706F; // 4.5:1 on the page
    }

    int dp(float value) {
        return base.dp(value);
    }

    TextView label(CharSequence value, float size, int color, boolean bold) {
        return base.label(value, size, color, bold);
    }

    LinearLayout column() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    /** Shows a fixed top bar over a scrolling page and returns the page's column. */
    LinearLayout show(View topBar) {
        LinearLayout root = column();
        root.setBackgroundColor(page);
        root.addView(topBar, new LinearLayout.LayoutParams(-1, dp(56)));
        LinearLayout content = column();
        content.setPadding(dp(20), 0, dp(20), dp(40));
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        AppWindow.show(activity, root);
        return content;
    }

    /** Keeps lines readable on a tablet: a column in the middle. */
    LinearLayout narrow(LinearLayout page) {
        LinearLayout column = column();
        int screen = activity.getResources().getConfiguration().screenWidthDp;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(screen > MAX_WIDTH_DP + 40 ? dp(MAX_WIDTH_DP) : -1, -2);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(column, params);
        return column;
    }

    /** A button on the left, something in the middle, and something on the right (or null). */
    FrameLayout topBar(View left, View middle, View right) {
        FrameLayout bar = new FrameLayout(activity);
        bar.addView(left, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        bar.addView(middle, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        if (right != null) bar.addView(right, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
        bar.setPadding(dp(8), 0, dp(8), 0);
        return bar;
    }

    /** The bar of a page inside: back, and the page's title. */
    FrameLayout pageBar(CharSequence title, Runnable back, View right) {
        TextView name = label(title, 17, text, true);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setMaxWidth(dp(activity.getResources().getConfiguration().screenWidthDp - 140));
        return topBar(iconButton(R.drawable.ic_link_back, R.string.link_back, back), name, right);
    }

    TextView wordmark() {
        TextView mark = label(activity.getString(R.string.settings_link).toUpperCase(java.util.Locale.ROOT), 16, RED, true);
        mark.setLetterSpacing(0.34f);
        return mark;
    }

    ImageView icon(int res, int color) {
        ImageView icon = new ImageView(activity);
        icon.setImageResource(res);
        icon.setImageTintList(ColorStateList.valueOf(color));
        return icon;
    }

    /** A 48dp round touch target around a 24dp icon. */
    ImageView iconButton(int res, int name, Runnable action) {
        ImageView button = icon(res, text);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setContentDescription(activity.getString(name));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(pressed()), null, shape(Color.WHITE, 24)));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    GradientDrawable shape(int color, float cornerDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(cornerDp));
        return shape;
    }

    private int pressed() {
        return dark ? 0x26FFFFFF : 0x14000000;
    }

    /** A card; rows inside are split by lines in the page's colour. */
    LinearLayout card() {
        LinearLayout group = column();
        group.setBackground(shape(card, 4));
        group.setClipToOutline(true);
        return group;
    }

    void add(LinearLayout group, View row, boolean lines) {
        if (lines && group.getChildCount() > 0) {
            View split = new View(activity);
            split.setBackgroundColor(line);
            group.addView(split, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        }
        group.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Icon, bold title, grey line below, and a chevron when it leads somewhere. */
    LinearLayout row(int iconRes, int iconColor, CharSequence title, CharSequence detail, Runnable action) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(66));
        row.setPadding(dp(20), dp(10), dp(16), dp(10));
        if (iconRes != 0) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(22), dp(22));
            params.setMarginEnd(dp(18));
            row.addView(icon(iconRes, iconColor), params);
        }
        LinearLayout texts = column();
        TextView name = label(title, 16, text, true);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);
        if (detail != null) {
            TextView small = label(detail, 13, secondary, false);
            small.setPadding(0, dp(4), 0, 0);
            texts.addView(small);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(14), dp(14));
            params.setMarginStart(dp(8));
            row.addView(icon(R.drawable.ic_settings_chevron, secondary), params);
            StateListDrawable highlight = new StateListDrawable();
            highlight.addState(new int[] { android.R.attr.state_pressed }, new ColorDrawable(pressed()));
            highlight.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
            row.setBackground(highlight);
            row.setOnClickListener(view -> action.run());
        }
        return row;
    }

    /** A row with a switch; {@code changed} gets the new value. */
    LinearLayout switchRow(int iconRes, CharSequence title, CharSequence detail, boolean on, IosSwitch.Listener changed) {
        LinearLayout row = row(iconRes, text, title, detail, null);
        IosSwitch toggle = new IosSwitch(activity);
        toggle.setContentDescription(title);
        toggle.setOn(on, false);
        toggle.setListener(changed);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(12));
        row.addView(toggle, params);
        return row;
    }

    /** A wide button in the text's colour. */
    TextView button(int textRes, Runnable action) {
        TextView button = label(activity.getString(textRes), 16, page, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(52));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x33000000 : 0x40FFFFFF), shape(text, 4), null));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    static LinearLayout.LayoutParams below(int marginPx) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = marginPx;
        return params;
    }

}
