package io.github.focus098xdd.luna.light;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** A slider as Lightroom draws it: the name, the value, and a thin line that fills from its resting place. */
@SuppressLint("ViewConstructor")
final class AdjustSlider extends LinearLayout {
    interface Listener {
        /** @param finished the finger was lifted */
        void onChange(float value, boolean finished);
    }

    private final float min;
    private final float step;
    private final TextView number;

    /**
     * @param step what one step changes; values under 1 show two decimals
     * @param colors the line's colours from left to right, or null for grey
     */
    AdjustSlider(LightUi ui, Context context, CharSequence name, float min, float max, float step, float value,
            int[] colors, Listener listener) {
        super(context);
        this.min = min;
        this.step = step;
        setOrientation(VERTICAL);
        setPadding(ui.dp(16), ui.dp(4), ui.dp(16), 0);
        LinearLayout texts = new LinearLayout(context);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        texts.addView(ui.label(name, 14, LightUi.TEXT), new LayoutParams(0, -2, 1));
        number = ui.label("", 14, LightUi.TEXT);
        texts.addView(number);
        addView(texts, new LayoutParams(-1, -2));

        Bar bar = new Bar(context, ui.dp(1), colors);
        bar.setMax(Math.round((max - min) / step));
        bar.setProgress(Math.round((value - min) / step));
        bar.setContentDescription(name);
        addView(bar, new LayoutParams(-1, ui.dp(34)));
        show(value);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean touching;

            @Override public void onProgressChanged(SeekBar view, int progress, boolean fromUser) {
                float now = value(progress);
                show(now);
                if (fromUser) listener.onChange(now, !touching); // keys and screen readers don't lift a finger
            }

            @Override public void onStartTrackingTouch(SeekBar view) {
                touching = true;
            }

            @Override public void onStopTrackingTouch(SeekBar view) {
                touching = false;
                listener.onChange(value(view.getProgress()), true);
            }
        });
        // A tap on the name puts it back to rest.
        texts.setOnClickListener(view -> {
            bar.setProgress(Math.round(-min / step));
            listener.onChange(0, true);
        });
    }

    private float value(int progress) {
        return Math.round((min + progress * step) * 100) / 100f;
    }

    private void show(float value) {
        number.setText(text(value, step < 1));
    }

    static String text(float value, boolean decimals) {
        String text = decimals ? String.format(Locale.getDefault(), "%.2f", Math.abs(value)) : String.valueOf(Math.round(Math.abs(value)));
        return value == 0 ? text : (value > 0 ? "+ " : "− ") + text;
    }

    @SuppressLint("AppCompatCustomView") // drawn here, nothing for AppCompat to tint
    private final class Bar extends SeekBar {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int unit;
        private final int[] colors;

        Bar(Context context, int unit, int[] colors) {
            super(context);
            this.unit = unit;
            this.colors = colors;
            setPadding(10 * unit, 0, 10 * unit, 0);
            setBackground(null);
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            float left = getPaddingLeft();
            float width = getWidth() - left - getPaddingRight();
            float y = getHeight() / 2f;
            float rest = left + width * (-min / step) / getMax();
            float knob = left + width * getProgress() / getMax();
            float radius = 9 * unit;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * unit);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFF6E6E6E);
            if (colors != null) paint.setShader(new LinearGradient(left, 0, left + width, 0, colors, null, Shader.TileMode.CLAMP));
            if (knob - radius > left) canvas.drawLine(left, y, knob - radius, y, paint);
            if (knob + radius < left + width) canvas.drawLine(knob + radius, y, left + width, y, paint);
            paint.setShader(null);
            paint.setColor(0xFFFFFFFF);
            if (colors == null && knob - radius > rest) canvas.drawLine(rest, y, knob - radius, y, paint);
            if (colors == null && knob + radius < rest) canvas.drawLine(knob + radius, y, rest, y, paint);
            canvas.drawCircle(knob, y, radius - unit, paint);
        }
    }
}
