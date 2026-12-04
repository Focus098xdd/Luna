package io.github.focus098xdd.luna;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;

/** Renders package icon resources with Luna's own configurable mask. */
public class AppIconView extends View {
    public enum MaskShape { ROUNDED_SQUARE, CIRCLE, SQUARE }

    /** Darkens the icon while it is pressed, like iOS. */
    private static final int PRESSED_SHADE = 0x59000000;

    private Drawable icon;
    private MaskShape maskShape = MaskShape.ROUNDED_SQUARE;
    private float cornerRadiusPx;
    private int renderedIconSizePx;
    private final Rect iconBounds = new Rect();
    private final RectF maskBounds = new RectF();
    private final Path maskPath = new Path();
    private final Rect tileBounds = new Rect();
    private final Paint pressedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public AppIconView(Context context) {
        super(context);
        setWillNotDraw(false);
        cornerRadiusPx = 15f * getResources().getDisplayMetrics().density;
        pressedPaint.setColor(PRESSED_SHADE);
    }

    public AppIconView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        cornerRadiusPx = 15f * getResources().getDisplayMetrics().density;
        pressedPaint.setColor(PRESSED_SHADE);
    }

    public void setIconDrawable(Drawable drawable) {
        if (icon == drawable) return;
        if (icon != null) icon.setCallback(null);
        icon = drawable;
        if (icon != null) {
            icon.setCallback(this);
            icon.setState(getDrawableState());
            icon.setVisible(getVisibility() == VISIBLE, false);
        }
        invalidate();
    }

    public void setMaskShape(MaskShape shape, float cornerRadiusPx) {
        maskShape = shape == null ? MaskShape.ROUNDED_SQUARE : shape;
        this.cornerRadiusPx = Math.max(0f, cornerRadiusPx);
        invalidate();
    }

    public void setRenderedIconSizePx(int sizePx) {
        renderedIconSizePx = Math.max(0, sizePx);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (icon == null) return;

        if (!computeTileBounds(tileBounds)) return;
        int left = tileBounds.left;
        int top = tileBounds.top;
        int width = tileBounds.width();
        int height = tileBounds.height();

        maskBounds.set(left, top, left + width, top + height);
        maskPath.reset();
        switch (maskShape) {
            case CIRCLE:
                maskPath.addOval(maskBounds, Path.Direction.CW);
                break;
            case SQUARE:
                maskPath.addRect(maskBounds, Path.Direction.CW);
                break;
            case ROUNDED_SQUARE:
            default:
                float radius = Math.min(cornerRadiusPx, Math.min(width, height) / 2f);
                maskPath.addRoundRect(maskBounds, radius, radius, Path.Direction.CW);
                break;
        }

        int save = canvas.save();
        canvas.clipPath(maskPath);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && icon instanceof AdaptiveIconDrawable) {
            drawAdaptiveIcon(canvas, (AdaptiveIconDrawable) icon, left, top, width, height);
        } else {
            drawLegacyIcon(canvas, icon, left, top, width, height);
        }
        if (isPressed()) canvas.drawPath(maskPath, pressedPaint);
        canvas.restoreToCount(save);
    }

    /**
     * The drawn icon tile (without padding) in this view's coordinates. Used as the
     * starting rectangle of the app-open zoom. Returns false if the view has no room.
     */
    public boolean computeTileBounds(Rect out) {
        int contentLeft = getPaddingLeft();
        int contentTop = getPaddingTop();
        int contentWidth = getWidth() - contentLeft - getPaddingRight();
        int contentHeight = getHeight() - contentTop - getPaddingBottom();
        if (contentWidth <= 0 || contentHeight <= 0) return false;

        int size = Math.min(contentWidth, contentHeight);
        if (renderedIconSizePx > 0) size = Math.min(size, renderedIconSizePx);
        int left = contentLeft + (contentWidth - size) / 2;
        int top = contentTop + (contentHeight - size) / 2;
        out.set(left, top, left + size, top + size);
        return true;
    }

    private void drawAdaptiveIcon(Canvas canvas, AdaptiveIconDrawable adaptive,
                                  int left, int top, int width, int height) {
        // Adaptive icons use a 72dp safe area in a 108dp viewport. Expand both layers
        // around the tile before applying Luna's mask, without drawing Android's mask.
        int insetX = Math.round(width * AdaptiveIconDrawable.getExtraInsetFraction());
        int insetY = Math.round(height * AdaptiveIconDrawable.getExtraInsetFraction());
        Rect layerBounds = new Rect(left - insetX, top - insetY,
                left + width + insetX, top + height + insetY);
        Drawable background = adaptive.getBackground();
        Drawable foreground = adaptive.getForeground();
        if (background != null) {
            background.setBounds(layerBounds);
            background.draw(canvas);
        }
        if (foreground != null) {
            foreground.setBounds(layerBounds);
            foreground.draw(canvas);
        }
    }

    private void drawLegacyIcon(Canvas canvas, Drawable drawable,
                                int left, int top, int width, int height) {
        int intrinsicWidth = drawable.getIntrinsicWidth();
        int intrinsicHeight = drawable.getIntrinsicHeight();
        if (intrinsicWidth <= 0) intrinsicWidth = width;
        if (intrinsicHeight <= 0) intrinsicHeight = height;

        float scale = Math.min(width / (float) intrinsicWidth, height / (float) intrinsicHeight);
        int drawWidth = Math.max(1, Math.round(intrinsicWidth * scale));
        int drawHeight = Math.max(1, Math.round(intrinsicHeight * scale));
        int drawLeft = left + (width - drawWidth) / 2;
        int drawTop = top + (height - drawHeight) / 2;
        iconBounds.set(drawLeft, drawTop, drawLeft + drawWidth, drawTop + drawHeight);
        drawable.setBounds(iconBounds);
        drawable.draw(canvas);
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (icon != null && icon.isStateful()) icon.setState(getDrawableState());
        invalidate(); // pressed shade
    }

    @Override protected boolean verifyDrawable(Drawable who) {
        return who == icon || super.verifyDrawable(who);
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (icon != null) icon.setVisible(visibility == VISIBLE, false);
    }
}
