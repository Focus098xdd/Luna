package io.github.focus098xdd.luna.widgets;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.IosContextMenu;

import java.io.File;

/**
 * Photos widget: one independently selected image fills this widget's card. The long-press
 * menu opens the photo picker for this widget only.
 */
final class PhotosWidgetView extends WidgetView {
    private final Runnable onPhotosChanged = this::reload;
    private final String widgetId;
    private File photo;
    /** {@link #photo}'s modification time when it was loaded: a newly picked image keeps the same file name. */
    private long photoStamp;
    private Bitmap current;
    private Bitmap previous;
    private float fade = 1f;
    private ValueAnimator fader;
    /** Counts loads, so a slow decode never replaces a newer photo. */
    private int generation;
    private Shader placeholder;

    /** A photos widget of the given size and persistent identity. */
    PhotosWidgetView(Context context, WidgetCatalog.Size size, String widgetId) {
        super(context, size);
        this.widgetId = widgetId;
    }

    /** Follows the photo set, catching up if it changed while the widget was off screen. */
    @Override void onStart() {
        PhotoStore.addListener(onPhotosChanged);
        reload();
    }

    /** Stops following the photo set. */
    @Override void onStop() {
        PhotoStore.removeListener(onPhotosChanged);
    }

    /** Adds "Choose Photos" to the long-press menu. */
    @Override public void addMenuItems(IosContextMenu menu) {
        menu.addItem(R.drawable.ic_menu_wallpaper, R.string.photos_choose, false,
                () -> PhotoStore.pick(getContext(), widgetId));
    }

    /** Loads the picture again at the new size. */
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        placeholder = null;
        if (photo != null) show(photo);
    }

    /** Loads this widget's picture, unless the one already shown is still the right one. */
    private void reload() {
        File selected = PhotoStore.photo(getContext(), widgetId);
        long stamp = selected == null ? 0 : selected.lastModified();
        if (current != null && selected != null && selected.equals(photo) && stamp == photoStamp) return;
        photo = selected;
        photoStamp = stamp;
        if (photo != null) {
            show(photo);
            return;
        }
        generation++; // drop a load that is still running
        previous = null;
        current = null;
        invalidate();
    }

    /** Loads this widget's selected image and fades it over the previous one. */
    private void show(File selected) {
        if (getWidth() == 0) return;
        int request = ++generation;
        PhotoStore.load(selected, getWidth(), getHeight(), bitmap -> {
            if (request != generation || bitmap == null) return;
            if (fader != null) fader.cancel();
            previous = current;
            current = bitmap;
            if (previous == null) {
                fade = 1f;
                invalidate();
                return;
            }
            fader = ValueAnimator.ofFloat(0f, 1f);
            fader.setDuration(700);
            fader.addUpdateListener(animation -> {
                fade = (float) animation.getAnimatedValue();
                if (fade >= 1f) previous = null;
                invalidate();
            });
            fader.start();
        });
    }

    /** Draws the picture (cross-fading from the previous one), or the empty-state card. */
    @Override protected void onDraw(Canvas canvas) {
        float radius = 34 * u;
        if (current == null) {
            if (placeholder == null) {
                placeholder = new LinearGradient(0, 0, getWidth(), getHeight(), 0xFF7D7AFF, 0xFFDA8FFF,
                        Shader.TileMode.CLAMP);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(placeholder);
            fillCard(canvas);
            paint.setShader(null);
            drawIcon(canvas, R.drawable.ic_menu_wallpaper, getWidth() / 2f, getHeight() / 2f - 14 * u, 52 * u, 0xFFFFFFFF);
            font(16, 0xFFFFFFFF, true, Paint.Align.CENTER);
            drawLine(canvas, getContext().getString(preview ? R.string.widget_photos : R.string.photos_empty),
                    getWidth() / 2f, getHeight() / 2f + 44 * u, getWidth() - 24 * u);
            return;
        }
        if (previous != null && fade < 1f) drawBitmap(canvas, previous, card, radius, 255);
        drawBitmap(canvas, current, card, radius, Math.round(255 * fade));
    }
}
