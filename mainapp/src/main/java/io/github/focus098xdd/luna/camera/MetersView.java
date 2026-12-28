package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The histogram of red, green and blue, and, while there is sound, how loud it is on the left and the right. */
@SuppressLint("ViewConstructor")
final class MetersView extends View {
    private static final int[] COLORS = { 0xB3FF4040, 0xB340E050, 0xB34D8DFF };
    private static final float WARN = -18;
    private static final float HOT = -6;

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
        sound = on;
        invalidate();
    }

    void setBins(int[] bins) {
        this.bins = bins;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float gap = 10 * density;
        float half = sound ? (getWidth() - gap) / 2 : Math.min(getWidth(), 160 * density);
        if (bins != null) drawHistogram(canvas, half, getHeight());
        if (!sound) return;
        drawLevel(canvas, 0, audio.left, half + gap, getHeight() * 0.18f);
        drawLevel(canvas, 1, audio.right, half + gap, getHeight() * 0.56f);
        postInvalidateDelayed(40);
    }

    private void drawHistogram(Canvas canvas, float width, float height) {
        int bins = Viewfinder.BINS;
        int most = 1;
        for (int c = 0; c < 3; c++) for (int i = 1; i < bins - 1; i++) most = Math.max(most, this.bins[c * bins + i]); // pure black and white would flatten the rest
        int all = 0;
        for (int i = 0; i < bins; i++) all += this.bins[i];
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66000000);
        canvas.drawRect(0, 0, width, height, paint);
        float edge = 3 * density;
        for (int c = 0; c < 3; c++) {
            path.rewind();
            path.moveTo(edge, height);
            for (int i = 0; i < bins; i++) {
                float x = edge + (width - 2 * edge) * i / (bins - 1);
                path.lineTo(x, height - height * (float) Math.sqrt(Math.min(1, this.bins[c * bins + i] / (float) most)));
            }
            path.lineTo(width - edge, height);
            path.close();
            paint.setColor(COLORS[c]);
            canvas.drawPath(path, paint);
            // Lights at the ends: more than 1% of this colour is lost.
            float third = height / 3;
            if (this.bins[c * bins] > all / 100) canvas.drawRect(0, c * third, edge - density, (c + 1) * third - density, paint);
            if (this.bins[c * bins + bins - 1] > all / 100) canvas.drawRect(width - edge + density, c * third, width, (c + 1) * third - density, paint);
        }
    }

    private void drawLevel(Canvas canvas, int channel, float level, float left, float top) {
        long now = System.currentTimeMillis();
        shown[channel] = Math.max(level, shown[channel] - 1.2f); // up at once, down slowly
        if (level >= peak[channel] || now - peakAt[channel] > 1500) {
            peak[channel] = level;
            peakAt[channel] = now;
        }
        float width = getWidth() - left;
        float bottom = top + getHeight() * 0.26f;
        float[] ends = { AudioMeter.SILENT, WARN, HOT, 0 };
        int[] colors = { 0xFF35C24A, 0xFFE8C32E, 0xFFE5342B };
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) {
            float from = left + width * place(ends[i]);
            float to = left + width * place(ends[i + 1]);
            paint.setColor(colors[i] & 0x40FFFFFF);
            canvas.drawRect(from, top, to, bottom, paint);
            paint.setColor(colors[i]);
            float until = Math.min(to, left + width * place(shown[channel]));
            if (until > from) canvas.drawRect(from, top, until, bottom, paint);
        }
        if (peak[channel] <= AudioMeter.SILENT) return;
        float x = left + width * place(peak[channel]);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRect(x - 2 * density, top, x, bottom, paint);
    }

    /** From silence, 0, to the loudest possible, 1. */
    private static float place(float decibels) {
        return 1 - decibels / AudioMeter.SILENT;
    }
}
