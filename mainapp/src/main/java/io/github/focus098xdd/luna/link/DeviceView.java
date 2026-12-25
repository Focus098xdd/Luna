package io.github.focus098xdd.luna.link;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** The picture of a linked device: a phone standing or a tablet lying, its screen dark while it can't be reached. */
final class DeviceView extends View {
    private static final int[] SKY = { 0xFF1B1F4B, 0xFF5B3F9E, 0xFFE8637C, 0xFFFFB36B };
    private static final int[] ICONS = { 0xFF34C759, 0xFF0A84FF, 0xFFFF9500, 0xFFFFFFFF };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean tablet;
    private final boolean on;

    DeviceView(Context context, boolean tablet, boolean on) {
        super(context);
        this.tablet = tablet;
        this.on = on;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the name and status say it all
    }

    @Override protected void onDraw(Canvas canvas) {
        float room = getHeight() * 0.9f;
        float height = tablet ? Math.min(room * 0.86f, getWidth() * 0.86f * 0.7f) : room;
        float width = tablet ? height / 0.7f : height * 0.485f;
        float left = (getWidth() - width) / 2f;
        float top = (room - height) / 2f;
        float unit = Math.min(width, height);
        RectF body = new RectF(left, top, left + width, top + height);

        // The shadow it stands on.
        paint.setColor(0x59000000);
        paint.setMaskFilter(new BlurMaskFilter(getHeight() * 0.03f, BlurMaskFilter.Blur.NORMAL));
        canvas.drawOval(left - width * 0.04f, body.bottom - getHeight() * 0.015f, body.right + width * 0.04f, body.bottom + getHeight() * 0.04f, paint);
        paint.setMaskFilter(null);

        float corner = unit * (tablet ? 0.075f : 0.16f);
        paint.setShader(new LinearGradient(left, top, body.right, body.bottom, 0xFF6A6A6F, 0xFF2A2A2D, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(body, corner, corner, paint);
        paint.setShader(null);
        body.inset(unit * 0.012f, unit * 0.012f);
        paint.setColor(0xFF08080A);
        canvas.drawRoundRect(body, corner * 0.94f, corner * 0.94f, paint);
        float bezel = unit * (tablet ? 0.045f : 0.03f);
        body.inset(bezel, bezel);
        corner = Math.max(corner - bezel * 1.4f, unit * 0.03f);
        if (on) paint.setShader(new LinearGradient(body.left, body.top, body.right, body.bottom, SKY, null, Shader.TileMode.CLAMP));
        else paint.setColor(0xFF161618);
        canvas.drawRoundRect(body, corner, corner, paint);
        paint.setShader(null);

        paint.setColor(0xFF08080A); // the camera
        if (!tablet) canvas.drawCircle(body.centerX(), body.top + unit * 0.065f, unit * 0.025f, paint);
        if (!on) return;
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        paint.setTextSize(unit * (tablet ? 0.16f : 0.24f));
        canvas.drawText("9:41", body.centerX(), body.top + body.height() * (tablet ? 0.32f : 0.24f), paint);

        // The dock.
        float icon = unit * (tablet ? 0.1f : 0.15f);
        float gap = icon * 0.32f;
        float dock = ICONS.length * icon + (ICONS.length + 1) * gap;
        float dockTop = body.bottom - icon - 3 * gap;
        paint.setColor(0x59FFFFFF);
        canvas.drawRoundRect(body.centerX() - dock / 2, dockTop, body.centerX() + dock / 2, dockTop + icon + 2 * gap, icon * 0.45f, icon * 0.45f, paint);
        for (int i = 0; i < ICONS.length; i++) {
            float x = body.centerX() - dock / 2 + gap + i * (icon + gap);
            paint.setColor(ICONS[i]);
            canvas.drawRoundRect(x, dockTop + gap, x + icon, dockTop + gap + icon, icon * 0.25f, icon * 0.25f, paint);
        }
    }
}
