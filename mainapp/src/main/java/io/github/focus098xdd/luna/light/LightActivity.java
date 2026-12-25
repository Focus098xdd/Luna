package io.github.focus098xdd.luna.light;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.wallpaper.WallpaperController;
import io.github.focus098xdd.luna.widgets.PhotoStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** LunaLight's first page: the photos that were added, in a grid. Tapping one opens {@link EditActivity}. */
public final class LightActivity extends Activity {
    private static final String TAG = "LunaLight";
    private static final int REQUEST_PHOTOS = 1;
    static final int THUMBNAIL_SIDE = 480;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> pictures = new LruCache<>(60);
    private PhotoLibrary library;
    private LightUi ui;
    private List<String> photos = new ArrayList<>();
    private GridView grid;
    private Grid adapter;
    private TextView empty;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LightUi.dark(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new LightUi(this);
        library = new PhotoLibrary(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LightUi.BLACK);
        TextView title = ui.base.label(getString(R.string.light_app), 26, LightUi.TEXT, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(ui.dp(16), 0, ui.dp(16), 0);
        root.addView(title, new FrameLayout.LayoutParams(-1, ui.dp(60)));

        grid = new GridView(this);
        grid.setVerticalSpacing(ui.dp(2));
        grid.setHorizontalSpacing(ui.dp(2));
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, ui.dp(96));
        adapter = new Grid();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> startActivity(
                new Intent(this, EditActivity.class).putExtra(EditActivity.EXTRA_PHOTO, photos.get(position))));
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            askToRemove(photos.get(position));
            return true;
        });
        FrameLayout.LayoutParams below = new FrameLayout.LayoutParams(-1, -1);
        below.topMargin = ui.dp(60);
        root.addView(grid, below);

        empty = ui.label(getString(R.string.light_empty), 15, LightUi.MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(0, 1.3f);
        empty.setPadding(ui.dp(40), 0, ui.dp(40), 0);
        root.addView(empty, new FrameLayout.LayoutParams(-1, -1));

        ImageView add = new ImageView(this);
        add.setImageResource(R.drawable.ic_light_add);
        add.setScaleType(ImageView.ScaleType.CENTER);
        add.setContentDescription(getString(R.string.light_add));
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(LightUi.ACCENT);
        add.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), circle, null));
        add.setElevation(ui.dp(6));
        add.setOnClickListener(view -> pick());
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(ui.dp(58), ui.dp(58), Gravity.BOTTOM | Gravity.END);
        corner.setMargins(0, 0, ui.dp(20), ui.dp(20));
        root.addView(add, corner);
        LightUi.show(this, root);
        setColumns();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        setColumns();
    }

    private void setColumns() {
        grid.setNumColumns(Math.max(3, getResources().getConfiguration().screenWidthDp / 170));
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdown();
    }

    private void refresh() {
        photos = library.photos();
        empty.setVisibility(photos.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void pick() {
        Intent intent = WallpaperController.createPickerIntent();
        if (Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction())) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        else intent.putExtra("android.provider.extra.PICK_IMAGES_MAX", 50); // MediaStore.EXTRA_PICK_IMAGES_MAX, API 33
        try {
            startActivityForResult(intent, REQUEST_PHOTOS);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.light_error_open, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_PHOTOS || result != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        worker.execute(() -> {
            for (Uri uri : uris) {
                String id = null;
                try {
                    id = library.add(uri);
                    library.saveThumbnail(id, PhotoStore.decode(this, uri, THUMBNAIL_SIDE));
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Add " + uri, e);
                    if (id != null) library.remove(id);
                    main.post(() -> Toast.makeText(this, R.string.light_error_open, Toast.LENGTH_SHORT).show());
                }
                main.post(this::refresh);
            }
        });
    }

    private void askToRemove(String id) {
        new IosDialog(this).title(getString(R.string.light_remove_title)).message(R.string.light_remove_text).cancel()
                .button(R.string.light_remove, IosDialog.Style.DESTRUCTIVE, () -> {
                    library.remove(id);
                    refresh();
                }).show();
    }

    private final class Grid extends BaseAdapter {
        @Override public int getCount() {
            return photos.size();
        }

        @Override public Object getItem(int position) {
            return photos.get(position);
        }

        @Override public long getItemId(int position) {
            return position;
        }

        @Override public View getView(int position, View old, ViewGroup parent) {
            ImageView view = old == null ? new Square(LightActivity.this) : (ImageView) old;
            String id = photos.get(position);
            String key = id + "/" + library.thumbnailTime(id); // changes with the edit
            view.setContentDescription(getString(R.string.light_photo, position + 1));
            view.setTag(key);
            Bitmap known = pictures.get(key);
            view.setImageBitmap(known);
            if (known == null) {
                worker.execute(() -> {
                    if (!key.equals(view.getTag())) return; // scrolled past
                    Bitmap picture = library.thumbnail(id);
                    if (picture == null) return;
                    main.post(() -> {
                        pictures.put(key, picture);
                        if (key.equals(view.getTag())) view.setImageBitmap(picture);
                    });
                });
            }
            return view;
        }
    }

    /** As high as it is wide. */
    private static final class Square extends androidx.appcompat.widget.AppCompatImageView {
        Square(Context context) {
            super(context);
            setScaleType(ScaleType.CENTER_CROP);
            setBackgroundColor(LightUi.PANEL);
        }

        @Override protected void onMeasure(int width, int height) {
            super.onMeasure(width, width);
        }
    }
}
