package io.github.focus098xdd.luna.overlay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import io.github.focus098xdd.luna.R;

/**
 * The AssistiveTouch button, drawn like iOS: a dark translucent rounded square with three
 * concentric circles, the innermost solid white. Geometry is in fractions of its size.
 */
public final class AssistiveTouchButton extends View {
    private static final int BACKGROUND = 0xA6262628;
    private static final float CORNER = 0.26f;
    private static final float[] RING_RADII = { 0.38f, 0.29f, 0.20f };
    private static final int[] RING_COLORS = { 0x40FFFFFF, 0x59FFFFFF, 0xF2FFFFFF };

    private static final int BORDER = 0x40FFFFFF;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** The floating AssistiveTouch button view. */
    public AssistiveTouchButton(Context context) {
        super(context);
        setContentDescription(context.getString(R.string.assistive_touch));
    }

    /** Draws the dark rounded square, its luminous edge and the three rings. */
    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        paint.setColor(BACKGROUND);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), size * CORNER, size * CORNER, paint);
        // Luminous glass edge.
        float stroke = Math.max(1f, getResources().getDisplayMetrics().density);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setColor(BORDER);
        float inset = stroke / 2f;
        canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset,
                size * CORNER - inset, size * CORNER - inset, paint);
        paint.setStyle(Paint.Style.FILL);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        for (int index = 0; index < RING_RADII.length; index++) {
            paint.setColor(RING_COLORS[index]);
            canvas.drawCircle(cx, cy, size * RING_RADII[index], paint);
        }
    }
}
