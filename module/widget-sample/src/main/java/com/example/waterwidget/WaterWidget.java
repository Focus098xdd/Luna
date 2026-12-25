package com.example.waterwidget;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Paint;

import io.github.focus098xdd.luna.widget.LunaWidget;
import io.github.focus098xdd.luna.widget.WidgetCanvas;
import io.github.focus098xdd.luna.widget.WidgetSize;

import java.time.LocalDate;

/** Counts today's glasses of water: tap + to add one. Copy this to start a widget of your own. */
public class WaterWidget extends LunaWidget {
    private static final int GOAL = 8;
    private static final int BLUE = 0xFF0A84FF;
    private static final float BUTTON = 30; // the + button's radius
    private static final float MARGIN = 20;

    @Override protected void onDraw(WidgetCanvas c) {
        int count = c.preview ? 5 : count();
        c.background(c.cardColor);
        c.text(getContext().getString(R.string.water), MARGIN, 40, 150, 20, BLUE, true, Paint.Align.LEFT);
        c.text(String.valueOf(count), MARGIN, 134, 150, 88, c.textColor, false, Paint.Align.LEFT);
        c.text(getContext().getString(R.string.glasses, GOAL), MARGIN, 214, 140, 17, c.secondaryColor, false,
                Paint.Align.LEFT);

        float x = c.width - MARGIN - BUTTON;
        float y = c.height - MARGIN - BUTTON;
        c.canvas.drawCircle(x, y, BUTTON, c.fill(BLUE));
        c.icon(R.drawable.ic_add, x, y, 30, 0xFFFFFFFF);

        if (c.size == WidgetSize.MEDIUM) {
            for (int glass = 0; glass < GOAL; glass++) {
                int color = glass < count ? BLUE : c.dark ? 0xFF48484A : 0xFFE5E5EA;
                c.canvas.drawCircle(230 + glass % 4 * 62, 50 + glass / 4 * 58, 20, c.fill(color));
            }
        }
    }

    @Override protected Intent onTap(String id, WidgetSize size, float x, float y) {
        boolean onButton = Math.hypot(x - (size.width - MARGIN - BUTTON), y - (size.height - MARGIN - BUTTON))
                < BUTTON + 10;
        if (onButton) {
            saved().edit().putInt(LocalDate.now().toString(), count() + 1).apply();
            update(getContext(), WaterWidget.class); // the tapped one is drawn again anyway; this is for the others
        }
        return null; // or new Intent(getContext(), SomeActivity.class) to open a screen
    }

    /** Once a minute, so the count starts again after midnight. */
    @Override protected long updateMillis() {
        return 60_000;
    }

    private int count() {
        return saved().getInt(LocalDate.now().toString(), 0);
    }

    private SharedPreferences saved() {
        return getContext().getSharedPreferences("water", Context.MODE_PRIVATE);
    }
}
