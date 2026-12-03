package io.github.focus098xdd.luna;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * Root of the launchpad overlay. Detects a downward drag (to dismiss) and horizontal swipes
 * (to change page) anywhere on it, including over icons, and reports them to a {@link Listener}.
 */
public class LaunchpadLayout extends FrameLayout {
    public interface Listener {
        void onPageSwipe(boolean forward);
        /** Finger has dragged {@code distance} px down since the gesture started. */
        void onDismissDrag(float distance);
        void onDismissRelease(boolean dismiss);
    }

    private static final int MODE_NONE = 0;
    private static final int MODE_DISMISS = 1;
    private static final int MODE_PAGE = 2;
    /** Fraction of the height, or fling speed in dp/s, that commits a dismiss. */
    private static final float DISMISS_DISTANCE = 0.2f;
    private static final float DISMISS_VELOCITY_DP = 900f;
    private static final float PAGE_SWIPE_DP = 48f;

    private final int touchSlop;
    private Listener listener;
    private VelocityTracker velocityTracker;
    private float downX;
    private float downY;
    private int mode = MODE_NONE;

    public LaunchpadLayout(Context context) {
        this(context, null);
    }

    public LaunchpadLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        handleTouch(event);
        return mode != MODE_NONE;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        handleTouch(event);
        return true; // Swallow touches so nothing reaches the home screen underneath.
    }

    /** Raw coordinates are used because this view moves while it is dragged. */
    private void handleTouch(MotionEvent event) {
        trackVelocity(event);
        float dx = event.getRawX() - downX;
        float dy = event.getRawY() - downY;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                mode = MODE_NONE;
                break;
            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_NONE) {
                    if (dy > touchSlop && dy > Math.abs(dx)) {
                        mode = MODE_DISMISS;
                        getParent().requestDisallowInterceptTouchEvent(true);
                    } else if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                        mode = MODE_PAGE;
                    }
                }
                if (mode == MODE_DISMISS && listener != null) listener.onDismissDrag(Math.max(0f, dy));
                break;
            case MotionEvent.ACTION_UP:
                if (mode == MODE_DISMISS && listener != null) {
                    velocityTracker.computeCurrentVelocity(1000);
                    float flingSpeed = DISMISS_VELOCITY_DP * getResources().getDisplayMetrics().density;
                    boolean dismiss = dy > getHeight() * DISMISS_DISTANCE
                            || (dy > 0 && velocityTracker.getYVelocity() > flingSpeed);
                    listener.onDismissRelease(dismiss);
                } else if (mode == MODE_PAGE && listener != null
                        && Math.abs(dx) > PAGE_SWIPE_DP * getResources().getDisplayMetrics().density) {
                    listener.onPageSwipe(dx < 0);
                }
                resetGesture();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_DISMISS && listener != null) listener.onDismissRelease(false);
                resetGesture();
                break;
            default:
                break;
        }
    }

    private void trackVelocity(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && velocityTracker != null) {
            velocityTracker.clear();
        }
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
        MotionEvent screenEvent = MotionEvent.obtain(event);
        screenEvent.setLocation(event.getRawX(), event.getRawY());
        velocityTracker.addMovement(screenEvent);
        screenEvent.recycle();
    }

    private void resetGesture() {
        mode = MODE_NONE;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }
}
