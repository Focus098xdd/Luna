package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.OverScroller;
import android.widget.SeekBar;

import java.util.function.IntConsumer;

/** A ruler that is pulled under a mark in the middle, for one value out of many. */
@SuppressLint("ViewConstructor")
final class RulerView extends View {
    private final float density = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final String[] values;
    private final int every;
    private final float gap;
    private final IntConsumer onChange;
    private int selected;
    /** How far it was pulled, in pixels. */
    private float place;

    /** @param every writes every so many values under their marks; the others only get a mark */
    RulerView(Context context, Typeface font, CharSequence name, String[] values, int every, int selected, IntConsumer onChange) {
        super(context);
        this.values = values;
        this.every = every;
        this.onChange = onChange;
        gap = (every == 1 ? 58 : 9) * density;
        paint.setTypeface(font);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFontFeatureSettings("tnum");
        paint.setStrokeCap(Paint.Cap.ROUND);
        scroller = new OverScroller(context);
        setContentDescription(name);
        setFocusable(true);
        this.selected = Math.max(0, Math.min(values.length - 1, selected));
        place = this.selected * gap;
        describe();
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) {
                scroller.forceFinished(true);
                return true;
            }

            @Override public boolean onScroll(MotionEvent from, MotionEvent to, float dx, float dy) {
                move(place + dx);
                return true;
            }

            @Override public boolean onFling(MotionEvent from, MotionEvent to, float vx, float vy) {
                scroller.fling(Math.round(place), 0, Math.round(-vx), 0, 0, Math.round((values.length - 1) * gap), 0, 0);
                postInvalidateOnAnimation();
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent event) {
                scroller.startScroll(Math.round(place), 0, Math.round(event.getX() - getWidth() / 2f), 0, 200);
                postInvalidateOnAnimation();
                return true;
            }
        });
    }

    private void move(float to) {
        place = Math.max(0, Math.min((values.length - 1) * gap, to));
        select(Math.round(place / gap));
        invalidate();
    }

    private void select(int index) {
        if (index == selected) return;
        selected = index;
        describe();
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        onChange.accept(index);
    }

    private void describe() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) setStateDescription(values[selected]);
    }

    @SuppressLint("ClickableViewAccessibility") // screen readers use the scroll actions below
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        boolean used = gestures.onTouchEvent(event);
        if ((event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) && scroller.isFinished()) settle();
        return used;
    }

    /** Stops with a value under the mark. */
    private void settle() {
        scroller.startScroll(Math.round(place), 0, Math.round(selected * gap - place), 0, 150);
        postInvalidateOnAnimation();
    }

    @Override public void computeScroll() {
        if (!scroller.computeScrollOffset()) return;
        move(scroller.getCurrX());
        if (scroller.isFinished() && Math.abs(selected * gap - place) > 1) settle();
        else postInvalidateOnAnimation();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(SeekBar.class.getName());
        if (selected > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if (selected < values.length - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
        int by = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0;
        if (by == 0) return super.performAccessibilityAction(action, arguments);
        move((selected + by) * gap);
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        float middle = getWidth() / 2f;
        int first = Math.max(0, (int) ((place - middle) / gap) - every);
        int last = Math.min(values.length - 1, (int) ((place + middle) / gap) + every);
        paint.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        for (int i = first; i <= last; i++) {
            float x = middle + i * gap - place;
            boolean written = i % every == 0;
            float away = Math.min(1, Math.abs(x - middle) / middle);
            paint.setColor((int) (255 * (1 - away * away)) << 24 | (i == selected && every == 1 ? CameraActivity.ACCENT & 0xFFFFFF : 0xFFFFFF));
            paint.setStrokeWidth(1.5f * density);
            canvas.drawLine(x, 5 * density, x, (written ? 15 : 11) * density, paint);
            if (written) canvas.drawText(values[i], x, 34 * density, paint);
        }
        paint.setColor(CameraActivity.ACCENT);
        paint.setStrokeWidth(3 * density);
        canvas.drawLine(middle, 2 * density, middle, 19 * density, paint);
    }
}
