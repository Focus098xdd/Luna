package io.github.focus098xdd.luna.controlcenter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Control center slider: a pill track with a white fill from the left and an icon on top.
 * Dragging is relative, like iOS: the value follows the finger's movement rather than
 * jumping to where the finger lands.
 */
public class ControlSliderView extends View {
    public interface Listener {
        /** Return false to refuse the drag (e.g. a missing permission was requested instead). */
        boolean onStartTracking(ControlSliderView slider);
        void onValueChanged(ControlSliderView slider, float value);
        void onStopTracking(ControlSliderView slider);
    }

    // Figma: track white 19% -> 26% (vertical), fill white 50%.
    private static final int TRACK_TOP = 0x30FFFFFF;
    private static final int TRACK_BOTTOM = 0x42FFFFFF;
    private static final int FILL = 0x80FFFFFF;
    /** Inset shadow (0 0 4px rgba(0,0,0,.25)) approximated by three fading strokes. */
    private static final int[] SHADOW_ALPHAS = { 0x2E, 0x17, 0x08 };

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trackPath = new Path();
    private final RectF bounds = new RectF();
    private Drawable icon;
    private int iconInsetPx;
    private int iconSizePx;
    private float value;
    private boolean tracking;
    private float startX;
    private float startValue;
    private Listener listener;

    /** Code constructor. */
    public ControlSliderView(Context context) {
        this(context, null);
    }

    /** Inflation constructor. */
    public ControlSliderView(Context context, AttributeSet attrs) {
        super(context, attrs);
        fillPaint.setColor(FILL);
        shadowPaint.setStyle(Paint.Style.STROKE);
        setClickable(true);
    }

    /** Icon drawn {@code insetPx} from the top-left, {@code sizePx} square. */
    public void setIcon(Drawable drawable, int insetPx, int sizePx) {
        icon = drawable;
        iconInsetPx = insetPx;
        iconSizePx = sizePx;
        invalidate();
    }

    /** Receives drag start, value changes and drag end. */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Current value, 0 to 1. */
    public float getValue() {
        return value;
    }

    /** True while the user drags the slider. */
    public boolean isTracking() {
        return tracking;
    }

    /** Sets the value without notifying the listener. Ignored while the user is dragging. */
    public void setValue(float newValue) {
        if (tracking) return;
        value = clamp(newValue);
        invalidate();
    }

    /** Recomputes the rounded track shape for the new size. */
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        bounds.set(0, 0, w, h);
        trackPath.reset();
        trackPath.addRoundRect(bounds, h / 2f, h / 2f, Path.Direction.CW);
        trackPaint.setShader(new LinearGradient(0, 0, 0, h, TRACK_TOP, TRACK_BOTTOM, Shader.TileMode.CLAMP));
        shadowPaint.setStrokeWidth(Math.max(1f, h / 60f));
    }

    /** Draws the track, the filled part and the icon. */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int save = canvas.save();
        canvas.clipPath(trackPath);
        canvas.drawRect(bounds, trackPaint);
        // The fill's right edge is square; its left side takes the track's round cap.
        canvas.drawRect(0, 0, getWidth() * value, getHeight(), fillPaint);
        float stroke = shadowPaint.getStrokeWidth();
        for (int index = 0; index < SHADOW_ALPHAS.length; index++) {
            shadowPaint.setColor(SHADOW_ALPHAS[index] << 24);
            float inset = stroke * (index + 0.5f);
            float radius = Math.max(0f, getHeight() / 2f - inset);
            canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset,
                    radius, radius, shadowPaint);
        }
        canvas.restoreToCount(save);

        if (icon != null) {
            icon.setBounds(iconInsetPx, iconInsetPx, iconInsetPx + iconSizePx, iconInsetPx + iconSizePx);
            icon.draw(canvas);
        }
    }

    /** Drags the value relative to where the finger went down, like iOS sliders. */
    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (listener != null && !listener.onStartTracking(this)) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                tracking = true;
                startX = event.getX();
                startValue = value;
                animate().scaleX(1.02f).scaleY(1.04f).setDuration(120).start();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) return false;
                float updated = clamp(startValue + (event.getX() - startX) / Math.max(1, getWidth()));
                if (updated != value) {
                    value = updated;
                    invalidate();
                    if (listener != null) listener.onValueChanged(this, value);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!tracking) return false;
                tracking = false;
                animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                if (listener != null) listener.onStopTracking(this);
                return true;
            default:
                return tracking;
        }
    }

    /** Limits v to 0..1. */
    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
