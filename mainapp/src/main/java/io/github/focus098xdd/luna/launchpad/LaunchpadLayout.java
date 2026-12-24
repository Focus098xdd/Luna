package io.github.focus098xdd.luna.launchpad;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import io.github.focus098xdd.luna.apps.AppIconView;

/**
 * Root of the launchpad overlay. Detects horizontal drags (the page follows the finger and
 * turns or springs back on release) anywhere on it, including over icons, and taps on blank
 * space (to close), and reports them to a {@link Listener}. Only an icon's visible tile counts as content, so the gaps between
 * icons are blank space too.
 */
public class LaunchpadLayout extends FrameLayout {
    public interface Listener {
        /** The finger moved {@code dx} px sideways since the drag was recognised. */
        void onPageDrag(float dx);

        /** The drag ended ({@code velocityX} in px/s; 0 when cancelled). */
        void onPageRelease(float dx, float velocityX);

        /** A tap that landed on no icon tile, search field or other clickable view. */
        void onBlankTap();
    }

    private static final int MODE_NONE = 0;
    private static final int MODE_PAGE = 1;

    private final int touchSlop;
    private final Rect tile = new Rect();
    private final int[] location = new int[2];
    private Listener listener;
    private float downX;
    private float downY;
    private int mode = MODE_NONE;
    /** The current gesture started on blank space, so this view handles it, not a child. */
    private boolean downOnBlank;
    private VelocityTracker velocity;
    /** Where the page drag started (the slop is not part of the drag). */
    private float dragStartX;

    /** Code constructor. */
    public LaunchpadLayout(Context context) {
        this(context, null);
    }

    /** Inflation constructor. */
    public LaunchpadLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    /** Receives page drags, releases and blank taps. */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Takes over a gesture once it becomes a sideways drag or started on blank space. */
    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        handleTouch(event);
        return mode != MODE_NONE || downOnBlank;
    }

    /** Tracks the gesture and swallows touches so the home screen underneath gets none. */
    @Override public boolean onTouchEvent(MotionEvent event) {
        handleTouch(event);
        return true; // Swallow touches so nothing reaches the home screen underneath.
    }

    /** Raw coordinates, so hit tests can compare against getLocationOnScreen. */
    private void handleTouch(MotionEvent event) {
        float dx = event.getRawX() - downX;
        float dy = event.getRawY() - downY;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                mode = MODE_NONE;
                downOnBlank = !hitsContent(this, downX, downY);
                if (velocity == null) velocity = VelocityTracker.obtain(); else velocity.clear();
                velocity.addMovement(event);
                break;
            case MotionEvent.ACTION_MOVE:
                if (velocity != null) velocity.addMovement(event);
                if (mode == MODE_NONE && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                    mode = MODE_PAGE;
                    dragStartX = downX + Math.signum(dx) * touchSlop;
                }
                if (mode == MODE_PAGE && listener != null) listener.onPageDrag(event.getRawX() - dragStartX);
                break;
            case MotionEvent.ACTION_UP:
                if (velocity != null) velocity.addMovement(event);
                if (listener != null) {
                    if (mode == MODE_PAGE) {
                        float speed = 0f;
                        if (velocity != null) {
                            velocity.computeCurrentVelocity(1000);
                            speed = velocity.getXVelocity();
                        }
                        listener.onPageRelease(event.getRawX() - dragStartX, speed);
                    } else if (mode == MODE_NONE && downOnBlank
                            && Math.abs(dx) <= touchSlop && Math.abs(dy) <= touchSlop) {
                        listener.onBlankTap();
                    }
                }
                resetGesture();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_PAGE && listener != null) listener.onPageRelease(event.getRawX() - dragStartX, 0f);
                resetGesture();
                break;
            default:
                break;
        }
    }

    /** True if a screen point hits an icon (tile or name) or another clickable view. */
    private boolean hitsContent(View view, float rawX, float rawY) {
        if (view.getVisibility() != View.VISIBLE) return false;
        view.getLocationOnScreen(location);
        int x = (int) rawX - location[0];
        int y = (int) rawY - location[1];
        if (x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) return false;
        if (view instanceof AppIconView) {
            return ((AppIconView) view).computeHitBounds(tile) && tile.contains(x, y); // icon + name
        }
        if (view != this && (view.isClickable() || view.isLongClickable())) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                if (hitsContent(group.getChildAt(index), rawX, rawY)) return true;
            }
        }
        return false;
    }

    /** Forgets the current gesture. */
    private void resetGesture() {
        mode = MODE_NONE;
        downOnBlank = false;
    }
}
