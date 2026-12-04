package io.github.focus098xdd.luna;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * Root of the control center overlay. Modules are clickable, so only touches on blank space
 * reach {@link #onTouchEvent}; a tap there, or a swipe up, asks the listener to dismiss.
 */
public class ControlCenterLayout extends FrameLayout {
    public interface Listener {
        void onDismissRequested();
    }

    private static final float DISMISS_SWIPE_DP = 48f;

    private final int touchSlop;
    private Listener listener;
    private float downX;
    private float downY;

    public ControlCenterLayout(Context context) {
        this(context, null);
    }

    public ControlCenterLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                break;
            case MotionEvent.ACTION_UP:
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                boolean tap = Math.abs(dx) <= touchSlop && Math.abs(dy) <= touchSlop;
                boolean swipeUp = -dy > DISMISS_SWIPE_DP * getResources().getDisplayMetrics().density
                        && -dy > Math.abs(dx);
                if ((tap || swipeUp) && listener != null) listener.onDismissRequested();
                break;
            default:
                break;
        }
        return true; // Swallow touches so nothing reaches the home screen underneath.
    }
}
