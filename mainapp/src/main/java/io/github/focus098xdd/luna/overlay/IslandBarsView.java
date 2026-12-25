package io.github.focus098xdd.luna.overlay;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * The Dynamic Island's "now playing" bars: four rounded bars that bounce while music plays
 * and rest low when paused. Tinted with the cover art's colour.
 */
final class IslandBarsView extends View {
    private static final int BARS = 4;
    /** Each bar's speed and phase, so they move out of step like a level meter. */
    private static final float[] SPEED = { 1.0f, 1.45f, 0.8f, 1.2f };
    private static final float[] PHASE = { 0f, 1.7f, 3.1f, 4.6f };
    private static final float REST = 0.25f;
    /** Seconds between drawings: the bars may be on screen for hours. */
    private static final float STEP = 0.06f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator ticker = ValueAnimator.ofFloat(0f, 1f);
    private boolean playing;
    private float time;

    /** Creates the bars with a one-second looping animation. */
    IslandBarsView(Context context) {
        super(context);
        paint.setColor(0xFFFFFFFF);
        ticker.setDuration(1000);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(animation -> {
            float now = animation.getCurrentPlayTime() / 1000f;
            if (now >= time && now - time < STEP) return;
            time = now;
            invalidate();
        });
    }

    /** Sets the bars' colour (from the cover art). */
    void setColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    /** Bounces the bars while playing, rests them when paused. */
    void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        updateTicker();
        invalidate();
    }

    /** Resumes the animation if playing. */
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateTicker();
    }

    /** Stops the animation. */
    @Override protected void onDetachedFromWindow() {
        ticker.cancel();
        super.onDetachedFromWindow();
    }

    /** Runs the animation only while visible. */
    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateTicker();
    }

    /** Starts or stops the animation to match playing, attached and visible. */
    private void updateTicker() {
        boolean run = playing && isAttachedToWindow() && isShown();
        if (run && !ticker.isStarted()) {
            ticker.start();
        } else if (!run && ticker.isStarted()) {
            ticker.cancel();
        }
    }

    /** Draws four rounded bars at heights from out-of-step sine waves. */
    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        float gap = width / (BARS * 2.5f);
        float barWidth = (width - gap * (BARS - 1)) / BARS;
        float radius = barWidth / 2f;
        for (int index = 0; index < BARS; index++) {
            float level = REST;
            if (playing) {
                double wave = Math.sin(time * Math.PI * 2 * SPEED[index] + PHASE[index]);
                level = REST + (1f - REST) * (float) (0.5 + 0.5 * wave);
            }
            float barHeight = Math.max(barWidth, height * level);
            float left = index * (barWidth + gap);
            float top = (height - barHeight) / 2f;
            canvas.drawRoundRect(left, top, left + barWidth, top + barHeight, radius, radius, paint);
        }
    }
}
