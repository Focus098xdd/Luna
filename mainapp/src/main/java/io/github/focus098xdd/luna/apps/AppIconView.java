package io.github.focus098xdd.luna.apps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.RequiresApi;

import io.github.focus098xdd.luna.R;

/**
 * Renders package icon resources with Luna's own configurable mask. With a label
 * ({@link #setLabel}, used on the home grid) the icon sits at the top and the app name is
 * drawn centred underneath it in white with a soft shadow, like iOS.
 */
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
    private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private CharSequence label;
    private float labelGapPx;

    /** Creates an empty icon view (rounded-square mask, default corners). */
    public AppIconView(Context context) {
        super(context);
        setWillNotDraw(false);
        cornerRadiusPx = 15f * getResources().getDisplayMetrics().density;
        pressedPaint.setColor(PRESSED_SHADE);
    }

    /** Inflation constructor. */
    public AppIconView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        cornerRadiusPx = 15f * getResources().getDisplayMetrics().density;
        pressedPaint.setColor(PRESSED_SHADE);
    }

    /** Sets the drawable to draw inside the mask. */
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

    /** The drawable inside the mask. */
    public Drawable getIconDrawable() {
        return icon;
    }

    /** Sets the mask shape and, for rounded squares, its corner radius in pixels. */
    public void setMaskShape(MaskShape shape, float cornerRadiusPx) {
        maskShape = shape == null ? MaskShape.ROUNDED_SQUARE : shape;
        this.cornerRadiusPx = Math.max(0f, cornerRadiusPx);
        invalidate();
    }

    /** Shows {@code text} under the icon ({@code null} = icon only, centred in the view). */
    public void setLabel(CharSequence text, float textSizePx, float gapPx) {
        label = text;
        labelGapPx = gapPx;
        labelPaint.setTextSize(textSizePx);
        labelPaint.setColor(0xFFFFFFFF);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setShadowLayer(textSizePx * 0.25f, 0f, textSizePx * 0.06f, 0x80000000);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            labelPaint.setTypeface(getResources().getFont(R.font.inter));
        }
        invalidate();
    }

    /** Extra height a label of {@code textSizePx} needs below the icon. */
    public static int labelHeight(float textSizePx, float gapPx) {
        return Math.round(gapPx + textSizePx * 1.35f);
    }

    /** Caps the drawn icon size (the view may be larger, e.g. a grid cell). */
    public void setRenderedIconSizePx(int sizePx) {
        renderedIconSizePx = Math.max(0, sizePx);
        invalidate();
    }

    /** Draws the icon clipped to its mask, the pressed shade, and the label if any. */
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
        drawLabel(canvas);
    }

    /**
     * The touchable part: the icon tile plus, with a label, the name under it (as wide as the
     * text, at least the tile). Returns false if the view has no room.
     */
    public boolean computeHitBounds(Rect out) {
        if (!computeTileBounds(out)) return false;
        if (TextUtils.isEmpty(label)) return true;
        float available = getWidth() - getPaddingLeft() - getPaddingRight();
        float textWidth = Math.min(available, labelPaint.measureText(label, 0, label.length()));
        float centerX = getPaddingLeft() + available / 2f;
        out.left = Math.min(out.left, Math.round(centerX - textWidth / 2f));
        out.right = Math.max(out.right, Math.round(centerX + textWidth / 2f));
        out.bottom += labelHeight(labelPaint.getTextSize(), labelGapPx);
        return true;
    }

    /** Draws the app name centred under the icon, shortened with an ellipsis to fit. */
    private void drawLabel(Canvas canvas) {
        if (TextUtils.isEmpty(label)) return;
        float available = getWidth() - getPaddingLeft() - getPaddingRight();
        CharSequence shown = TextUtils.ellipsize(label, labelPaint, available, TextUtils.TruncateAt.END);
        float centerX = getPaddingLeft() + available / 2f;
        float baseline = tileBounds.bottom + labelGapPx - labelPaint.ascent();
        canvas.drawText(shown, 0, shown.length(), centerX, baseline, labelPaint);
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
        // With a label the icon sits at the top and the name goes underneath.
        int top = label != null ? contentTop : contentTop + (contentHeight - size) / 2;
        out.set(left, top, left + size, top + size);
        return true;
    }

    /** Draws both adaptive icon layers enlarged around the tile, so Luna's mask replaces Android's. */
    @RequiresApi(Build.VERSION_CODES.O) // only called on Android 8+ (adaptive icons)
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

    /** Draws a non-adaptive icon fitted and centred in the tile. */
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

    /** Passes the pressed state to the icon and redraws the pressed shade. */
    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (icon != null && icon.isStateful()) icon.setState(getDrawableState());
        invalidate(); // pressed shade
    }

    /** Lets the icon drawable animate itself. */
    @Override protected boolean verifyDrawable(Drawable who) {
        return who == icon || super.verifyDrawable(who);
    }

    /** Tells the icon drawable whether it is visible (pauses animated icons). */
    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (icon != null) icon.setVisible(visibility == VISIBLE, false);
    }
}
