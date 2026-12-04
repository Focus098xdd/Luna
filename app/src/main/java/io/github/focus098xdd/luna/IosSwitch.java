package io.github.focus098xdd.luna;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** An iOS-style on/off switch (51 x 31): a green pill when on, the knob slides across. */
final class IosSwitch extends View {
    interface Listener {
        void onChanged(boolean on);
    }

    private static final float WIDTH_DP = 51f;
    private static final float HEIGHT_DP = 31f;
    private static final float KNOB_INSET_DP = 2f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int onColor;
    private final int offColor;
    private final float density;
    private boolean on;
    /** 0 = off, 1 = on; animated between. */
    private float position;
    private ValueAnimator animator;
    private Listener listener;

    IosSwitch(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        onColor = context.getColor(R.color.settings_switch_on);
        offColor = context.getColor(R.color.settings_switch_off);
        knob.setColor(0xFFFFFFFF);
        knobShadow.setColor(0x26000000);
        setClickable(true);
        setOnClickListener(view -> setOn(!on, true));
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    boolean isOn() {
        return on;
    }

    /** Changes the state; {@code fromUser} animates and notifies the listener. */
    void setOn(boolean value, boolean fromUser) {
        if (value == on && !fromUser) return;
        on = value;
        setContentDescription(getContext().getString(on ? R.string.settings_on : R.string.settings_off));
        if (animator != null) animator.cancel();
        if (!fromUser) {
            position = on ? 1f : 0f;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(position, on ? 1f : 0f);
        animator.setDuration(220);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            position = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.start();
        if (listener != null) listener.onChanged(on);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(Math.round(WIDTH_DP * density), Math.round(HEIGHT_DP * density));
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        float radius = height / 2f;
        track.setColor((int) new ArgbEvaluator().evaluate(position, offColor, onColor));
        canvas.drawRoundRect(0, 0, width, height, radius, radius, track);

        float inset = KNOB_INSET_DP * density;
        float knobRadius = radius - inset;
        float left = inset + knobRadius;
        float right = width - inset - knobRadius;
        float cx = left + (right - left) * position;
        canvas.drawCircle(cx, radius + density, knobRadius, knobShadow);
        canvas.drawCircle(cx, radius, knobRadius, knob);
    }
}
