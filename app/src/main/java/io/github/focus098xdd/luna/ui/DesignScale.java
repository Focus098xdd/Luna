package io.github.focus098xdd.luna.ui;

import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Converts a Figma design canvas to screen pixels. There are two canvases: 1200 x 720 for a
 * tablet in landscape, as drawn, and 440 x 980 for a phone in portrait, where one design unit
 * is about one dp. Layout XML is written with canvas px values as dp; {@link #scaleInflatedTree}
 * rescales a tree so the whole canvas fits the screen.
 */
public final class DesignScale {
    public static final float TABLET_WIDTH = 1200f;
    public static final float TABLET_HEIGHT = 720f;
    public static final float PHONE_WIDTH = 440f;
    public static final float PHONE_HEIGHT = 980f;
    /** A screen whose shortest side is under this many dp is treated as a phone. */
    private static final int PHONE_SMALLEST_WIDTH_DP = 600;

    // Control center selector panels (over the module area), in design units.
    private static final float TABLET_PANEL_LEFT = 760f;
    private static final float TABLET_PANEL_TOP = 40f;
    private static final float TABLET_PANEL_WIDTH = 400f;
    private static final float TABLET_PANEL_HEIGHT = 640f;
    private static final float PHONE_PANEL_LEFT = 20f;
    private static final float PHONE_PANEL_TOP = 420f;
    private static final float PHONE_PANEL_WIDTH = 400f;
    private static final float PHONE_PANEL_HEIGHT = 448f;

    private final Resources resources;

    /** Scales against context's screen size. */
    public DesignScale(Context context) {
        resources = context.getResources();
    }

    /** True on a phone (shortest side under 600 dp); phones use the 440 x 980 portrait canvas. */
    public static boolean isPhoneScreen(Context context) {
        return context.getResources().getConfiguration().smallestScreenWidthDp
                < PHONE_SMALLEST_WIDTH_DP;
    }

    /** True on a phone; see {@link #isPhoneScreen}. */
    public boolean isPhone() {
        return resources.getConfiguration().smallestScreenWidthDp < PHONE_SMALLEST_WIDTH_DP;
    }

    /** Width of the design canvas this device uses, in design units. */
    public float designWidth() {
        return isPhone() ? PHONE_WIDTH : TABLET_WIDTH;
    }

    /** Height of the design canvas this device uses, in design units. */
    public float designHeight() {
        return isPhone() ? PHONE_HEIGHT : TABLET_HEIGHT;
    }

    /** Screen pixels per design unit: the whole design canvas must fit the screen. */
    public float factor() {
        return Math.min(resources.getDisplayMetrics().widthPixels / designWidth(),
                resources.getDisplayMetrics().heightPixels / designHeight());
    }

    /** Design units to screen pixels. */
    public int px(float designUnits) {
        return Math.round(designUnits * factor());
    }

    /** A dimen written in design dp (res/values/dimens.xml) converted to screen pixels. */
    public int dimen(int dimenRes) {
        return px(resources.getDimension(dimenRes) / resources.getDisplayMetrics().density);
    }

    /** Real dp to pixels (for the few things not on the design canvas). */
    public int dp(float value) {
        return Math.round(value * resources.getDisplayMetrics().density);
    }

    /** Screen pixels beside the scaled canvas; the control center's module column moves into it. */
    public int extraWidthPx() {
        return Math.max(0, resources.getDisplayMetrics().widthPixels - px(designWidth()));
    }

    /** Home grid columns: 4 on a phone, 6 on a tablet. Page size stays 24 either way. */
    public int gridColumns() {
        return isPhone() ? 4 : 6;
    }

    /** Home grid rows: 6 on a phone, 4 on a tablet. Page size stays 24 either way. */
    public int gridRows() {
        return isPhone() ? 6 : 4;
    }

    /** Left edge of the control center's Wi-Fi / Bluetooth / media selector, in pixels. */
    public int controlPanelLeft() {
        return px(isPhone() ? PHONE_PANEL_LEFT : TABLET_PANEL_LEFT);
    }

    /** Top edge of the control center's selector, in pixels. */
    public int controlPanelTop() {
        return px(isPhone() ? PHONE_PANEL_TOP : TABLET_PANEL_TOP);
    }

    /** Width of the control center's selector, in pixels. */
    public int controlPanelWidth() {
        return px(isPhone() ? PHONE_PANEL_WIDTH : TABLET_PANEL_WIDTH);
    }

    /** Height of the control center's selector, in pixels. */
    public int controlPanelHeight() {
        return px(isPhone() ? PHONE_PANEL_HEIGHT : TABLET_PANEL_HEIGHT);
    }

    /**
     * Multiplies every fixed size, margin, padding and text size in an inflated tree so dp
     * values written for the design canvas fit this screen. Call once, right after inflating.
     */
    public void scaleInflatedTree(View root) {
        scale(root, factor() / resources.getDisplayMetrics().density);
    }

    /** Multiplies one view's sizes, margins, padding and text size by factor, then its children. */
    private static void scale(View view, float factor) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) {
            if (params.width > 0) params.width = Math.round(params.width * factor);
            if (params.height > 0) params.height = Math.round(params.height * factor);
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
                int start = margins.getMarginStart();
                int end = margins.getMarginEnd();
                margins.leftMargin = Math.round(margins.leftMargin * factor);
                margins.rightMargin = Math.round(margins.rightMargin * factor);
                margins.topMargin = Math.round(margins.topMargin * factor);
                margins.bottomMargin = Math.round(margins.bottomMargin * factor);
                margins.setMarginStart(Math.round(start * factor));
                margins.setMarginEnd(Math.round(end * factor));
            }
            view.setLayoutParams(params);
        }
        view.setPaddingRelative(Math.round(view.getPaddingStart() * factor),
                Math.round(view.getPaddingTop() * factor),
                Math.round(view.getPaddingEnd() * factor),
                Math.round(view.getPaddingBottom() * factor));
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, text.getTextSize() * factor);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                scale(group.getChildAt(index), factor);
            }
        }
    }
}
