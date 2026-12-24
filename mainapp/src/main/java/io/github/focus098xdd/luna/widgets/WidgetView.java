package io.github.focus098xdd.luna.widgets;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.IosContextMenu;

/**
 * Base of every home-screen widget: an opaque, rounded Apple-style card drawn on a canvas.
 * Subclasses draw in design units ({@link #u} = px per unit, from the card's width), so the
 * same code draws the widget on the home grid and its smaller preview in the gallery.
 *
 * <p>A widget is "active" while it is attached and visible on screen; {@link #onStart} /
 * {@link #onStop} bracket that (receivers, listeners) and {@link #tickInterval} redraws it
 * on a timer meanwhile. In the gallery ({@link #setPreview}) it does not react to taps.
 */
public abstract class WidgetView extends View {
    /** Corner radius of the card, in design units. */
    private static final float RADIUS = 34f;

    final WidgetCatalog.Size size;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    final RectF card = new RectF();
    /** Screen pixels per design unit. */
    float u = 1f;
    boolean preview;

    private final Typeface regular;
    private final Typeface bold;
    private final Matrix shaderMatrix = new Matrix();
    private boolean active;
    private float tapX;
    private float tapY;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!active) return;
            onTick();
            long interval = tickInterval();
            if (interval > 0) postDelayed(this, interval);
        }
    };

    /** A widget card of the given size. */
    WidgetView(Context context, WidgetCatalog.Size size) {
        super(context);
        this.size = size;
        Typeface inter = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? context.getResources().getFont(R.font.inter) : Typeface.DEFAULT;
        regular = inter;
        bold = Typeface.create(inter, Typeface.BOLD);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), RADIUS * u);
            }
        });
        setOnClickListener(view -> {
            if (!preview) onTap(tapX, tapY);
        });
    }

    /** Preview mode (the gallery): sample content where there is none, and no tap actions. */
    public void setPreview(boolean preview) {
        this.preview = preview;
        setClickable(!preview);
        invalidate();
    }

    /** Adds this widget's own rows (e.g. Change City) to its long-press menu. */
    public void addMenuItems(IosContextMenu menu) { }

    /** Milliseconds between {@link #onTick} calls while active; 0 = no timer. */
    long tickInterval() {
        return 0;
    }

    /** Runs every {@link #tickInterval} while active; redraws by default. */
    void onTick() {
        invalidate();
    }

    /** The widget became visible: start listening for whatever it shows. */
    void onStart() { }

    /** The widget is no longer visible: stop listening. */
    void onStop() { }

    /** A tap at (x, y) inside the card (never in preview mode). */
    void onTap(float x, float y) { }

    /** Restarts the timer, after {@link #tickInterval} changed. */
    final void restartTicking() {
        removeCallbacks(tick);
        long interval = tickInterval();
        if (active && interval > 0) postDelayed(tick, interval);
    }

    /** Keeps the design-unit scale and the card bounds in step with the view's size. */
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        u = width / size.designWidth;
        card.set(0, 0, width, height);
        invalidateOutline();
    }

    /** Remembers where the finger is, so a click knows what was tapped. */
    @SuppressLint("ClickableViewAccessibility") // clicks still go through performClick in super
    @Override public boolean onTouchEvent(MotionEvent event) {
        tapX = event.getX();
        tapY = event.getY();
        return super.onTouchEvent(event);
    }

    /** Becomes active once on screen. */
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateActive();
    }

    /** Stops when removed from the screen. */
    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        setActive(false); // the view still reports itself attached and shown at this point
    }

    /** Follows the window (Luna going to the background stops the widget). */
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateActive();
    }

    /** Follows the page: widgets on other home pages are hidden, so they stop. */
    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateActive();
    }

    /** Starts or stops the widget when it appears on or leaves the screen. */
    private void updateActive() {
        setActive(isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown());
    }

    /** Runs {@link #onStart} or {@link #onStop} and the timer when the state changes. */
    private void setActive(boolean now) {
        if (now == active) return;
        active = now;
        removeCallbacks(tick);
        if (active) {
            onStart();
            invalidate();
            long interval = tickInterval();
            if (interval > 0) postDelayed(tick, interval);
        } else {
            onStop();
        }
    }

    // ---- Drawing helpers (sizes in design units) ----

    /** Fills the whole rounded card with the paint as it is set up (colour or shader). */
    final void fillCard(Canvas canvas) {
        canvas.drawRoundRect(card, RADIUS * u, RADIUS * u, paint);
    }

    /** Fills the whole rounded card with one colour. */
    final void fillCard(Canvas canvas, int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        fillCard(canvas);
    }

    /** Sets {@link #paint} to a plain fill colour. */
    final void fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    /** Sets {@link #paint} to a round-capped stroke, width in design units. */
    final void stroke(int color, float width) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width * u);
        paint.setColor(color);
    }

    /** Sets {@link #text} up: size in design units, colour, weight and alignment. */
    final void font(float sizeUnits, int color, boolean isBold, Paint.Align align) {
        text.setTextSize(sizeUnits * u);
        text.setColor(color);
        text.setTypeface(isBold ? bold : regular);
        text.setTextAlign(align);
    }

    /** Draws one line with {@link #text} at pixel (x, baseline), cut with "…" past maxWidth px. */
    final void drawLine(Canvas canvas, CharSequence line, float x, float baseline, float maxWidth) {
        if (line == null) return;
        CharSequence fitted = TextUtils.ellipsize(line, text, Math.max(0f, maxWidth), TextUtils.TruncateAt.END);
        canvas.drawText(fitted, 0, fitted.length(), x, baseline, text);
    }

    /** Draws a bitmap into a rounded rectangle (pixels), scaled to cover it like centerCrop. */
    final void drawBitmap(Canvas canvas, Bitmap bitmap, RectF target, float radiusPx, int alpha) {
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = Math.max(target.width() / bitmap.getWidth(), target.height() / bitmap.getHeight());
        shaderMatrix.setScale(scale, scale);
        shaderMatrix.postTranslate(target.centerX() - bitmap.getWidth() * scale / 2f,
                target.centerY() - bitmap.getHeight() * scale / 2f);
        shader.setLocalMatrix(shaderMatrix);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha(alpha);
        paint.setShader(shader);
        canvas.drawRoundRect(target, radiusPx, radiusPx, paint);
        paint.setShader(null);
        paint.setAlpha(255);
    }

    /** Draws a vector icon tinted with color, centred on pixel (cx, cy), sizePx wide and tall. */
    final void drawIcon(Canvas canvas, int drawableRes, float cx, float cy, float sizePx, int color) {
        Drawable icon = getContext().getDrawable(drawableRes);
        if (icon == null) return;
        icon = icon.mutate();
        icon.setTint(color);
        int half = Math.round(sizePx / 2f);
        icon.setBounds(Math.round(cx) - half, Math.round(cy) - half, Math.round(cx) + half, Math.round(cy) + half);
        icon.draw(canvas);
    }

    /** color with its alpha replaced by alpha (0-255). */
    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
