package io.github.focus098xdd.luna.link;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A small lying battery, filled as far as it's charged: green, or red when nearly empty. */
final class BatteryView extends View {
    private static final int LOW = 20;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int percent;

    BatteryView(Context context, int percent) {
        super(context);
        this.percent = percent;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the number is next to it
    }

    @Override protected void onDraw(Canvas canvas) {
        float line = getHeight() * 0.11f;
        float body = getWidth() * 0.9f;
        paint.setColor(percent <= LOW ? LinkUi.RED : LinkUi.GREEN);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(line);
        float corner = getHeight() * 0.28f;
        canvas.drawRoundRect(line / 2, line / 2, body - line / 2, getHeight() - line / 2, corner, corner, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(body + line * 0.5f, getHeight() * 0.33f, getWidth(), getHeight() * 0.67f, paint);
        float inset = line * 2;
        float full = body - 2 * inset;
        canvas.drawRoundRect(inset, inset, inset + full * percent / 100f, getHeight() - inset, corner * 0.4f, corner * 0.4f, paint);
    }
}
