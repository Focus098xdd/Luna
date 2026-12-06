package io.github.focus098xdd.luna;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * An iOS-style context menu (white in the light theme, dark grey in the dark theme; colours
 * from R.color.menu_*): a rounded panel of full-width rows, each with its
 * label on the left and an icon on the right, hairline separators, destructive rows in red,
 * and toggle rows with a leading checkmark. It springs open from the anchor (an app icon,
 * which lifts slightly, or a point such as a long-press position). Tapping outside, Back, or
 * picking a row closes it.
 */
final class IosContextMenu {
    private static final float WIDTH_DP = 300f;
    private static final float ROW_HEIGHT_DP = 46f;
    private static final float CORNER_DP = 14f;
    private static final float GAP_DP = 8f;
    private static final float CHECK_COLUMN_DP = 28f;
    private static final float ANCHOR_LIFT = 1.08f;

    private static final class Item {
        final int iconRes;
        final int labelRes;
        final boolean destructive;
        final boolean toggle;
        final boolean checked;
        final Runnable action;

        Item(int iconRes, int labelRes, boolean destructive, boolean toggle, boolean checked, Runnable action) {
            this.iconRes = iconRes;
            this.labelRes = labelRes;
            this.destructive = destructive;
            this.toggle = toggle;
            this.checked = checked;
            this.action = action;
        }
    }

    private final Activity activity;
    private final View anchor;
    private final int background;
    private final int pressed;
    private final int separator;
    private final int text;
    private final int destructive;
    private final List<Item> items = new ArrayList<>();
    private PopupWindow window;
    private Runnable onDismiss;

    IosContextMenu(Activity activity, View anchor) {
        this.activity = activity;
        this.anchor = anchor;
        background = activity.getColor(R.color.menu_background);
        pressed = activity.getColor(R.color.menu_pressed);
        separator = activity.getColor(R.color.menu_separator);
        text = activity.getColor(R.color.menu_text);
        destructive = activity.getColor(R.color.menu_destructive);
    }

    IosContextMenu addItem(int iconRes, int labelRes, boolean destructive, Runnable action) {
        items.add(new Item(iconRes, labelRes, destructive, false, false, action));
        return this;
    }

    /** An on/off row: shows a checkmark before the label while {@code checked}. */
    IosContextMenu addToggle(int iconRes, int labelRes, boolean checked, Runnable action) {
        items.add(new Item(iconRes, labelRes, false, true, checked, action));
        return this;
    }

    boolean isEmpty() {
        return items.isEmpty();
    }

    void setOnDismiss(Runnable onDismiss) {
        this.onDismiss = onDismiss;
    }

    void show() {
        LinearLayout content = buildContent();
        window = new PopupWindow(content, dp(WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setOutsideTouchable(true);
        window.setElevation(dp(16));
        window.setAnimationStyle(0); // our own spring below
        boolean liftAnchor = anchor instanceof AppIconView;
        window.setOnDismissListener(() -> {
            if (liftAnchor) anchor.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
            if (onDismiss != null) onDismiss.run();
        });
        // App icon views are as wide as their grid column; line up with the visible icon.
        Rect tile = new Rect(0, 0, anchor.getWidth(), anchor.getHeight());
        if (liftAnchor) ((AppIconView) anchor).computeTileBounds(tile);
        window.showAsDropDown(anchor, tile.left, dp(GAP_DP) - (anchor.getHeight() - tile.bottom));

        if (liftAnchor) {
            anchor.animate().scaleX(ANCHOR_LIFT).scaleY(ANCHOR_LIFT).setDuration(180)
                    .setInterpolator(new OvershootInterpolator(2f)).start();
        }
        content.setAlpha(0f);
        content.setScaleX(0.6f);
        content.setScaleY(0.6f);
        content.post(() -> {
            // Grow out of the anchor: pivot on its centre, at the edge facing it.
            content.setPivotX(Math.min(tile.width() / 2f, content.getWidth()));
            content.setPivotY(window.isAboveAnchor() ? content.getHeight() : 0f);
            content.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(260)
                    .setInterpolator(new OvershootInterpolator(1.4f))
                    .start();
        });
    }

    void dismiss() {
        if (window != null && window.isShowing()) window.dismiss();
    }

    private LinearLayout buildContent() {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable background = new GradientDrawable();
        background.setColor(this.background);
        background.setCornerRadius(dp(CORNER_DP));
        content.setBackground(background);
        // Glass only over the home screen, whose wallpaper is what the glass samples.
        if (activity instanceof MainActivity) LiquidGlass.apply(content, dp(CORNER_DP), R.color.liquid_glass_menu_tint);
        content.setClipToOutline(true); // row highlights follow the rounded corners

        boolean checkColumn = false;
        for (Item item : items) checkColumn |= item.toggle;
        for (Item item : items) {
            if (content.getChildCount() > 0) {
                View separator = new View(activity);
                separator.setBackgroundColor(this.separator);
                content.addView(separator, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));
            }
            content.addView(buildRow(item, checkColumn), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
        }
        return content;
    }

    private View buildRow(Item item, boolean checkColumn) {
        int color = item.destructive ? destructive : text;
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(checkColumn ? 10 : 16), 0, dp(16), 0);
        StateListDrawable highlight = new StateListDrawable();
        highlight.addState(new int[] { android.R.attr.state_pressed }, new ColorDrawable(pressed));
        highlight.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        row.setBackground(highlight);
        row.setClickable(true);

        if (checkColumn) {
            // Keeps every label aligned when any row is a toggle, like iOS.
            ImageView check = new ImageView(activity);
            if (item.checked) {
                check.setImageResource(R.drawable.ic_menu_check);
                check.setImageTintList(ColorStateList.valueOf(text));
            }
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(dp(16), dp(16));
            checkParams.setMarginEnd(dp(CHECK_COLUMN_DP - 16));
            row.addView(check, checkParams);
        }

        TextView label = new TextView(activity);
        label.setText(item.labelRes);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            label.setTypeface(activity.getResources().getFont(R.font.inter));
        }
        label.setMaxLines(1);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(item.iconRes);
        icon.setImageTintList(ColorStateList.valueOf(color));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        iconParams.setMarginStart(dp(12));
        row.addView(icon, iconParams);

        if (item.toggle) row.setSelected(item.checked);
        row.setOnClickListener(view -> {
            dismiss();
            item.action.run();
        });
        return row;
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
