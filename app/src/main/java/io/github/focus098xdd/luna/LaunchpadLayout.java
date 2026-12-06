package io.github.focus098xdd.luna;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Root of the launchpad overlay. Detects horizontal swipes (to change page) anywhere on it,
 * including over icons, and taps on blank space (to close), and reports them to a
 * {@link Listener}. Only an icon's visible tile counts as content, so the gaps between
 * icons are blank space too.
 */
public class LaunchpadLayout extends FrameLayout {
    public interface Listener {
        void onPageSwipe(boolean forward);
        /** A tap that landed on no icon tile, search field or other clickable view. */
        void onBlankTap();
    }

    private static final int MODE_NONE = 0;
    private static final int MODE_PAGE = 1;
    private static final float PAGE_SWIPE_DP = 48f;

    private final int touchSlop;
    private final Rect tile = new Rect();
    private final int[] location = new int[2];
    private Listener listener;
    private float downX;
    private float downY;
    private int mode = MODE_NONE;
    /** The current gesture started on blank space, so this view handles it, not a child. */
    private boolean downOnBlank;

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
        return mode != MODE_NONE || downOnBlank;
    }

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
                break;
            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_NONE && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                    mode = MODE_PAGE;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (listener != null) {
                    if (mode == MODE_PAGE
                            && Math.abs(dx) > PAGE_SWIPE_DP * getResources().getDisplayMetrics().density) {
                        listener.onPageSwipe(dx < 0);
                    } else if (mode == MODE_NONE && downOnBlank
                            && Math.abs(dx) <= touchSlop && Math.abs(dy) <= touchSlop) {
                        listener.onBlankTap();
                    }
                }
                resetGesture();
                break;
            case MotionEvent.ACTION_CANCEL:
                resetGesture();
                break;
            default:
                break;
        }
    }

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

    private void resetGesture() {
        mode = MODE_NONE;
        downOnBlank = false;
    }
}
