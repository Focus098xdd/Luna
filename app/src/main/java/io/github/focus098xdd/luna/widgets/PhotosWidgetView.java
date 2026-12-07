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
import java.util.List;

/**
 * Photos widget: the pictures the user picked ({@link PhotoStore}) filling the whole card,
 * cross-fading to the next one every 20 seconds or on a tap. With no pictures yet, a tap
 * opens the photo picker; "Choose Photos" in the long-press menu replaces the set.
 */
final class PhotosWidgetView extends WidgetView {
    private static final long SHOW_MS = 20_000;

    private final Runnable onPhotosChanged = this::reload;
    private List<File> photos;
    private int index;
    private Bitmap current;
    private Bitmap previous;
    private float fade = 1f;
    private ValueAnimator fader;
    /** Counts loads, so a slow decode never replaces a newer photo. */
    private int generation;
    private Shader placeholder;

    /** A photos widget of the given size. */
    PhotosWidgetView(Context context, WidgetCatalog.Size size) {
        super(context, size);
    }

    /** Follows the photo set, catching up if it changed while the widget was off screen. */
    @Override void onStart() {
        PhotoStore.addListener(onPhotosChanged);
        if (!PhotoStore.photos(getContext()).equals(photos)) reload();
    }

    /** Stops following the photo set. */
    @Override void onStop() {
        PhotoStore.removeListener(onPhotosChanged);
    }

    /** Moves on to the next picture every 20 seconds. */
    @Override long tickInterval() {
        return preview ? 0 : SHOW_MS;
    }

    /** Shows the next picture. */
    @Override void onTick() {
        showNext();
    }

    /** No pictures: pick some. Otherwise: the next picture. */
    @Override void onTap(float x, float y) {
        if (photos == null || photos.isEmpty()) {
            PhotoStore.pick(getContext());
        } else {
            showNext();
            restartTicking();
        }
    }

    /** Adds "Choose Photos" to the long-press menu. */
    @Override public void addMenuItems(IosContextMenu menu) {
        menu.addItem(R.drawable.ic_menu_wallpaper, R.string.photos_choose, false, () -> PhotoStore.pick(getContext()));
    }

    /** Loads the picture again at the new size. */
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        placeholder = null;
        if (photos != null) show(index);
    }

    /** Re-reads the saved pictures and starts again from the first. */
    private void reload() {
        photos = PhotoStore.photos(getContext());
        previous = null;
        current = null;
        show(0);
        invalidate();
    }

    /** Fades to the picture after the current one (if there is more than one). */
    private void showNext() {
        if (photos == null || photos.size() < 2) return;
        show((index + 1) % photos.size());
    }

    /** Loads picture number {@code which} and fades it in over the one shown. */
    private void show(int which) {
        if (photos == null || photos.isEmpty() || getWidth() == 0) return;
        index = which % photos.size();
        int request = ++generation;
        PhotoStore.load(photos.get(index), getWidth(), getHeight(), bitmap -> {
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
