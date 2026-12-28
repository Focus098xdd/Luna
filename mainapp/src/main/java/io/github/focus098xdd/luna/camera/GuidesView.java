package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** What is drawn over the picture and never saved: frame guides, grid, safe area, and the place that was touched. */
@SuppressLint("ViewConstructor")
final class GuidesView extends View {
    static final String[] GUIDES = { "2.39:1", "2.35:1", "2:1", "1.85:1", "16:9", "4:3", "1:1", "4:5", "9:16" };
    private static final float[] SHAPES = { 2.39f, 2.35f, 2, 1.85f, 16 / 9f, 4 / 3f, 1, 4 / 5f, 9 / 16f };

    private final float density = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Viewfinder finder;
    Settings settings;
    private float aimX;
    private float aimY;
    /** As in {@link CameraEngine.Readings#aim}. */
    private int aim;
    private boolean locked;
    private boolean blink;

    GuidesView(Context context, Viewfinder finder, Settings settings) {
        super(context);
        this.finder = finder;
        this.settings = settings;
    }

    void aimAt(float x, float y, boolean locked) {
        aimX = x;
        aimY = y;
        this.locked = locked;
        setAim(1);
    }

    void setAim(int state) {
        if (aim == state) return;
        aim = state;
        invalidate();
    }

    int aim() {
        return aim;
    }

    /** The picture goes dark for a moment: a photo was taken. */
    void blink() {
        blink = true;
        invalidate();
        postDelayed(() -> {
            blink = false;
            invalidate();
        }, 80);
    }

    @Override protected void onDraw(Canvas canvas) {
        RectF at = finder.picture();
        if (blink) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            canvas.drawRect(at, paint);
            return;
        }
        paint.setStrokeWidth(density);
        if (settings.guides) {
            float[] in = Framing.fit(at.width(), at.height(), SHAPES[settings.guide]);
            RectF frame = new RectF(at.left + in[0], at.top + in[1], at.left + in[2], at.top + in[3]);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x73000000);
            canvas.drawRect(at.left, at.top, at.right, frame.top, paint);
            canvas.drawRect(at.left, frame.bottom, at.right, at.bottom, paint);
            canvas.drawRect(at.left, frame.top, frame.left, frame.bottom, paint);
            canvas.drawRect(frame.right, frame.top, at.right, frame.bottom, paint);
            line(0xCCFFFFFF);
            canvas.drawRect(frame, paint);
            at = frame; // the grid and the safe area are for what will be left
        }
        line(0x80FFFFFF);
        if (settings.grid == 1) {
            for (int i = 1; i < 3; i++) {
                canvas.drawLine(at.left + at.width() * i / 3, at.top, at.left + at.width() * i / 3, at.bottom, paint);
                canvas.drawLine(at.left, at.top + at.height() * i / 3, at.right, at.top + at.height() * i / 3, paint);
            }
        } else if (settings.grid == 2) {
            float arm = 16 * density;
            canvas.drawLine(at.centerX() - arm, at.centerY(), at.centerX() + arm, at.centerY(), paint);
            canvas.drawLine(at.centerX(), at.centerY() - arm, at.centerX(), at.centerY() + arm, paint);
        }
        if (settings.safeArea > 0) {
            float part = (1 - settings.safeArea / 100f) / 2;
            canvas.drawRect(at.left + at.width() * part, at.top + at.height() * part, at.right - at.width() * part, at.bottom - at.height() * part, paint);
        }
        if (aim == 0) return;
        line(aim == 1 ? 0xFFFFFFFF : aim == 2 ? 0xFF35E04A : 0xFFFF4D4D);
        paint.setStrokeWidth((locked ? 3 : 1.5f) * density);
        float side = 32 * density;
        canvas.drawRoundRect(aimX - side, aimY - side, aimX + side, aimY + side, 6 * density, 6 * density, paint);
    }

    private void line(int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
    }
}
