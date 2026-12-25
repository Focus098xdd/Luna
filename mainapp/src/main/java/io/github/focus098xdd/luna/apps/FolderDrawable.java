package io.github.focus098xdd.luna.apps;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import java.util.List;

/** A folder's icon: a see-through plate with its first nine apps. The icon view cuts its corners. */
final class FolderDrawable extends Drawable {
    private static final int PLATE = 0x66FFFFFF;
    private static final int ACROSS = 3;

    private final List<AppIconView> icons;

    /** {@code icons} are only drawn, never shown as views. */
    FolderDrawable(List<AppIconView> icons) {
        this.icons = icons;
    }

    @Override public void draw(@NonNull Canvas canvas) {
        canvas.drawColor(PLATE);
        Rect bounds = getBounds();
        float edge = bounds.width() * 0.13f;
        float gap = bounds.width() * 0.055f;
        int size = Math.round((bounds.width() - 2 * edge - (ACROSS - 1) * gap) / ACROSS);
        for (int i = 0; i < Math.min(icons.size(), ACROSS * ACROSS); i++) {
            AppIconView icon = icons.get(i);
            icon.layout(0, 0, size, size);
            int save = canvas.save();
            canvas.translate(bounds.left + edge + i % ACROSS * (size + gap), bounds.top + edge + i / ACROSS * (size + gap));
            icon.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    @Override public void setAlpha(int alpha) { }

    @Override public void setColorFilter(ColorFilter filter) { }

    @SuppressWarnings("deprecation") // abstract until Android 10
    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
