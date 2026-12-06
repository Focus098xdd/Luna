package io.github.focus098xdd.luna.ui;

import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Converts the Figma design canvas (1200 units wide) to screen pixels. Layout XML is written
 * with Figma px values as dp; {@link #scaleInflatedTree} rescales it so 1200dp fills the width.
 */
public final class DesignScale {
    public static final float DESIGN_WIDTH = 1200f;

    private final Resources resources;

    /** Scales against context's screen width. */
    public DesignScale(Context context) {
        resources = context.getResources();
    }

    /** Screen pixels per design unit. */
    public float factor() {
        return resources.getDisplayMetrics().widthPixels / DESIGN_WIDTH;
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

    /**
     * Multiplies every fixed size, margin, padding and text size in an inflated tree so dp
     * values written for the 1200dp canvas fill this screen. Call once, right after inflating.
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
