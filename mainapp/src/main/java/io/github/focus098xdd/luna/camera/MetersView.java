package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The histogram, and, while there is sound, how loud it is on the left and the right. */
@SuppressLint("ViewConstructor")
final class MetersView extends View {
    private static final int[] COLORS = { 0xFFFF453A, 0xFF30D158, 0xFF409CFF };
    private static final float WARN = -18;
    private static final float HOT = -6;
    /** Of the histogram, and of the sound level beside it. */
    private static final int WIDEST = 112;
    private static final int EDGE = 8;

    private final float density = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final AudioMeter audio;
    private boolean sound;
    private int[] bins;
    private final float[] shown = { AudioMeter.SILENT, AudioMeter.SILENT };
    private final float[] peak = { AudioMeter.SILENT, AudioMeter.SILENT };
    private final long[] peakAt = new long[2];

    MetersView(Context context, AudioMeter audio) {
        super(context);
        this.audio = audio;
    }

    void setSound(boolean on) {
        if (sound == on) return;
        sound = on;
        requestLayout();
        invalidate();
    }

    void setBins(int[] bins) {
        this.bins = bins;
        invalidate();
    }

    @Override protected void onMeasure(int width, int height) {
        int wanted = Math.round(WIDEST * density * (sound ? 2 : 1));
        setMeasuredDimension(resolveSize(wanted, width), MeasureSpec.getSize(height));
    }

    @Override protected void onDraw(Canvas canvas) {
        float half = getWidth() / (sound ? 2f : 1);
        if (bins != null) drawHistogram(canvas, half, getHeight());
        if (!sound) return;
        drawLevel(canvas, 0, audio.left, half, getHeight() * 0.30f);
        drawLevel(canvas, 1, audio.right, half, getHeight() * 0.58f);
        postInvalidateDelayed(40);
    }

    private void drawHistogram(Canvas canvas, float width, float height) {
        int bins = Viewfinder.BINS;
        int[] light = new int[bins];
        for (int c = 0; c < 3; c++) for (int i = 0; i < bins; i++) light[i] += this.bins[c * bins + i];
        int most = 1;
        for (int i = 1; i < bins - 1; i++) most = Math.max(most, light[i]); // pure black and white would flatten the rest
        int all = 0;
        for (int i = 0; i < bins; i++) all += this.bins[i];
        float edge = EDGE * density;
        float bottom = height - 7 * density;
        path.rewind();
        path.moveTo(edge, bottom);
        for (int i = 0; i < bins; i++) {
            float x = edge + (width - 2 * edge) * i / (bins - 1);
            path.lineTo(x, bottom - (bottom - 6 * density) * (float) Math.sqrt(Math.min(1, light[i] / (float) most)));
        }
        path.lineTo(width - edge, bottom);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD9FFFFFF);
        canvas.drawPath(path, paint);
        for (int c = 0; c < 3; c++) {
            paint.setColor(COLORS[c]);
            // Lights at the ends: more than 1% of this colour is lost.
            float dot = 1.5f * density;
            float y = height / 2 + (c - 1) * 5 * density;
            if (this.bins[c * bins] > all / 100) canvas.drawCircle(edge / 2, y, dot, paint);
            if (this.bins[c * bins + bins - 1] > all / 100) canvas.drawCircle(width - edge / 2, y, dot, paint);
        }
    }

    private void drawLevel(Canvas canvas, int channel, float level, float left, float top) {
        long now = System.currentTimeMillis();
        shown[channel] = Math.max(level, shown[channel] - 1.2f); // up at once, down slowly
        if (level >= peak[channel] || now - peakAt[channel] > 1500) {
            peak[channel] = level;
            peakAt[channel] = now;
        }
        float width = getWidth() - left - (EDGE + 2) * density;
        float bottom = top + getHeight() * 0.13f;
        float[] ends = { AudioMeter.SILENT, WARN, HOT, 0 };
        int[] colors = { 0xFF30D158, 0xFFFFD60A, 0xFFFF453A };
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) {
            float from = left + width * place(ends[i]);
            float to = left + width * place(ends[i + 1]);
            paint.setColor(colors[i] & 0x40FFFFFF);
            drawBar(canvas, from, top, to, bottom);
            paint.setColor(colors[i]);
            float until = Math.min(to, left + width * place(shown[channel]));
            if (until > from) drawBar(canvas, from, top, until, bottom);
        }
        if (peak[channel] <= AudioMeter.SILENT) return;
        float x = left + width * place(peak[channel]);
        paint.setColor(0xFFFFFFFF);
        drawBar(canvas, x - 2 * density, top, x, bottom);
    }

    private void drawBar(Canvas canvas, float left, float top, float right, float bottom) {
        float round = Math.min(right - left, bottom - top) / 2;
        canvas.drawRoundRect(left, top, right, bottom, round, round, paint);
    }

    /** From silence, 0, to the loudest possible, 1. */
    private static float place(float decibels) {
        return 1 - decibels / AudioMeter.SILENT;
    }
}
