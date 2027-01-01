package io.github.focus098xdd.luna.light;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.AppWindow;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.widgets.PhotoStore;

import org.json.JSONException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import ai.onnxruntime.OrtException;

/**
 * LunaLight's editor, laid out like Lightroom: the photo, the panel of the open tool, and the tools at the edge
 * (below on a phone held upright, on the right otherwise). Every change is kept at once; the photo's file never
 * changes, "Save" makes a new one. Objects are selected with {@link Sam3}.
 */
public final class EditActivity extends Activity {
    static final String EXTRA_PHOTO = "photo";
    private static final String TAG = "LunaLight";
    private static final int REQUEST_SAVE = 1;
    private static final int PREVIEW_SIDE = 2048;
    /** shortcut: larger photos are saved at this size (up to 36 MP); draw them in tiles to keep every pixel. */
    private static final int EXPORT_SIDE = 6000;
    private static final int HISTORY = 100;
    /** Less free memory than this and Android may close LunaLight while SAM 3 looks at the photo. */
    private static final long MEMORY_NEEDED = 1_600_000_000L;

    private enum Tool { PRESETS, CROP, EDIT, MASKS }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private PhotoLibrary library;
    private SamModel model;
    private Sam3 sam;
    private LightUi ui;
    private String id;

    private Bitmap photo;
    private float ratio = 1;
    private Edit edit = new Edit();
    /** The edits as saved, {@link #step} is the current one. */
    private final List<String> history = new ArrayList<>();
    private int step;

    private Tool tool = Tool.EDIT;
    private Adjust.Group group = Adjust.Group.LIGHT;
    /** The mask whose sliders are shown, or null. */
    private Edit.Mask mask;
    /** The mask's red colour is shown: until its first slider moves. */
    private boolean tinted;
    /** The object being selected: a mask not in the history yet, or null. */
    private Edit.Mask object;
    private final List<Sam3.Tap> taps = new ArrayList<>();
    private boolean adding = true;
    /** Counts the selections, so that a late answer to a cancelled one is dropped. */
    private int selection;
    /** The masks' pixels by file name. */
    private final Map<String, byte[]> pixels = new HashMap<>();
    /** The Auto Enhance under way, or null; a late answer of a cancelled one is dropped. */
    private Object enhancing;
    /** What Auto Enhance made of the sliders last, and with which style. */
    private float[] enhanced;
    private int style;
    /** What the last wish changed, in words, and the edit it made: they are shown as long as it is the current one. */
    private String said;
    private String saidOf;
    /** The photo is shown without its sliders and masks, to compare. */
    private boolean before;
    /** The edit as it was when the photo was opened. */
    private String opened;
    /** The crop's shape in the result, width / height; 0 for any. */
    private float cropRatio;

    private PhotoView view;
    private LinearLayout page;
    private FrameLayout panel;
    private LinearLayout groups;
    private LinearLayout tools;
    private TextView busy;
    private ImageView undo;
    private ImageView redo;
    private boolean wide;
    private Bitmap toSave;
    /** Stops the upscaling under way once it is true. */
    private AtomicBoolean upscaling = new AtomicBoolean();

    private final Runnable thumbnail = () -> view.render(new Develop.Look(edit, ratio, false, -1),
            LightActivity.THUMBNAIL_SIDE, bitmap -> {
                if (bitmap != null) work(() -> library.saveThumbnail(id, bitmap));
            });

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LightUi.dark(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = getIntent().getStringExtra(EXTRA_PHOTO);
        ui = new LightUi(this);
        library = new PhotoLibrary(this);
        model = new SamModel(this);
        edit = library.edit(id);
        opened = edit.toJson();
        history.add(opened);

        view = new PhotoView(this);
        view.listener = new PhotoView.Listener() {
            @Override public void onTap(float x, float y) {
                if (object != null) tapObject(x, y);
            }

            @Override public void onHold(boolean held) {
                if (photo == null || object != null) return;
                if (held || before) showBefore();
                else draw();
            }

            @Override public void onCrop(float[] crop, boolean finished) {
                edit.geometry.crop = crop;
                if (finished) commit();
            }
        };
        buildPage();
        AppWindow.onBack(this, this::back);
        showBusy(R.string.light_opening);
        worker.execute(() -> {
            try {
                Bitmap bitmap = PhotoStore.decode(this, library.uri(id), PREVIEW_SIDE);
                for (Edit.Mask each : edit.masks) {
                    byte[] data = library.mask(id, each.file);
                    main.post(() -> pixels.put(each.file, data));
                }
                main.post(() -> opened(bitmap));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Open", e);
                main.post(() -> {
                    Toast.makeText(this, R.string.light_error_open, Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        });
    }

    private void opened(Bitmap bitmap) {
        if (isDestroyed()) return;
        photo = bitmap;
        ratio = bitmap.getWidth() / (float) bitmap.getHeight();
        view.setPhoto(bitmap);
        hideBusy();
        uploadMasks();
        draw();
        showPanel();
    }

    // ---- Page ----

    private void buildPage() {
        Configuration config = getResources().getConfiguration();
        wide = config.screenWidthDp > config.screenHeightDp;
        if (view.getParent() != null) ((FrameLayout) view.getParent()).removeView(view);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        bar.addView(ui.iconButton(R.drawable.ic_link_back, R.string.light_back, this::back));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        undo = ui.iconButton(R.drawable.ic_light_undo, R.string.light_undo, () -> go(-1));
        redo = ui.iconButton(R.drawable.ic_light_redo, R.string.light_redo, () -> go(1));
        bar.addView(undo);
        bar.addView(redo);
        bar.addView(ui.iconButton(R.drawable.ic_light_upscale, R.string.light_upscale, this::upscale));
        bar.addView(ui.iconButton(R.drawable.ic_light_save, R.string.light_save, this::save));

        FrameLayout stage = new FrameLayout(this);
        stage.addView(view, new FrameLayout.LayoutParams(-1, -1));
        // Only words: a turning wheel takes the processor time SAM 3 needs.
        CharSequence busyText = busy == null ? "" : busy.getText();
        int busyShown = busy == null ? View.GONE : busy.getVisibility();
        busy = ui.chip(busyText, false, () -> { });
        busy.setClickable(false);
        busy.setVisibility(busyShown);
        FrameLayout.LayoutParams middle = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        middle.setMargins(ui.dp(16), 0, ui.dp(16), ui.dp(16));
        stage.addView(busy, middle);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(bar, new LinearLayout.LayoutParams(-1, ui.dp(52)));
        left.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        panel = new FrameLayout(this);
        panel.setBackgroundColor(LightUi.PANEL);
        groups = new LinearLayout(this);
        tools = new LinearLayout(this);
        for (LinearLayout strip : new LinearLayout[] { groups, tools }) {
            strip.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.CENTER);
            strip.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
            strip.setBackgroundColor(LightUi.PANEL);
        }
        page = new LinearLayout(this);
        page.setBackgroundColor(LightUi.BLACK);
        page.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (wide) {
            page.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
            page.addView(panel, new LinearLayout.LayoutParams(ui.dp(Math.min(330, config.screenWidthDp * 0.36f)), -1));
            page.addView(groups, new LinearLayout.LayoutParams(ui.dp(72), -1));
            page.addView(tools, new LinearLayout.LayoutParams(ui.dp(76), -1));
        } else {
            page.addView(left, new LinearLayout.LayoutParams(-1, 0, 1));
            page.addView(panel, new LinearLayout.LayoutParams(-1, ui.dp(Math.min(236, config.screenHeightDp * 0.3f))));
            page.addView(groups, new LinearLayout.LayoutParams(-1, ui.dp(62)));
            page.addView(tools, new LinearLayout.LayoutParams(-1, ui.dp(62)));
        }
        LightUi.show(this, page);
        showPanel();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        buildPage();
    }

    private void addTool(LinearLayout strip, int icon, int name, boolean selected, int color, Runnable action) {
        strip.addView(ui.tool(icon, name, selected, color, action),
                wide ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, -1, 1));
    }

    /** Shows what belongs to the open tool. */
    private void showPanel() {
        undo.setEnabled(step > 0 && object == null);
        redo.setEnabled(step < history.size() - 1 && object == null);
        undo.setAlpha(undo.isEnabled() ? 1 : 0.3f);
        redo.setAlpha(redo.isEnabled() ? 1 : 0.3f);
        tools.removeAllViews();
        addTool(tools, R.drawable.ic_light_presets, R.string.light_presets, tool == Tool.PRESETS, LightUi.ACCENT, () -> open(Tool.PRESETS));
        addTool(tools, R.drawable.ic_light_crop, R.string.light_crop, tool == Tool.CROP, LightUi.ACCENT, () -> open(Tool.CROP));
        addTool(tools, R.drawable.ic_light_edit, R.string.light_edit, tool == Tool.EDIT, LightUi.ACCENT, () -> open(Tool.EDIT));
        addTool(tools, R.drawable.ic_light_mask, R.string.light_masks, tool == Tool.MASKS, LightUi.ACCENT, () -> open(Tool.MASKS));

        boolean sliders = tool == Tool.EDIT || (tool == Tool.MASKS && mask != null);
        groups.setVisibility(sliders ? View.VISIBLE : View.GONE);
        groups.removeAllViews();
        if (sliders) {
            if (tool == Tool.EDIT) addTool(groups, R.drawable.ic_light_auto, R.string.light_auto, group == Adjust.Group.AUTO, LightUi.RAISED, () -> open(Adjust.Group.AUTO));
            addTool(groups, R.drawable.ic_light_light, R.string.light_light, group == Adjust.Group.LIGHT, LightUi.RAISED, () -> open(Adjust.Group.LIGHT));
            if (tool == Tool.EDIT) addTool(groups, R.drawable.ic_light_curve, R.string.light_curve, group == Adjust.Group.CURVE, LightUi.RAISED, () -> open(Adjust.Group.CURVE));
            addTool(groups, R.drawable.ic_light_color, R.string.light_color, group == Adjust.Group.COLOR, LightUi.RAISED, () -> open(Adjust.Group.COLOR));
            addTool(groups, R.drawable.ic_light_effects, R.string.light_effects, group == Adjust.Group.EFFECTS, LightUi.RAISED, () -> open(Adjust.Group.EFFECTS));
            addTool(groups, R.drawable.ic_light_detail, R.string.light_detail, group == Adjust.Group.DETAIL, LightUi.RAISED, () -> open(Adjust.Group.DETAIL));
        }

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, ui.dp(8), 0, ui.dp(8));
        if (photo != null) {
            if (tool == Tool.PRESETS) addPresets(list);
            else if (tool == Tool.CROP) addCrop(list);
            else if (tool == Tool.EDIT && group == Adjust.Group.AUTO) addAuto(list);
            else if (tool == Tool.EDIT) addSliders(list, edit.values);
            else if (object != null) addSelecting(list);
            else if (mask != null) addMask(list);
            else addMasks(list);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        panel.removeAllViews();
        panel.addView(scroll);
        view.setTaps(object == null ? new ArrayList<>() : taps);
        showCrop();
    }

    private void open(Tool next) {
        if (photo == null || (tool == next && mask == null)) return;
        if (object != null) cancelObject();
        stopEnhancing();
        tool = next;
        mask = null;
        showPanel();
        draw();
    }

    private void open(Adjust.Group next) {
        stopEnhancing();
        group = next;
        if (before) draw();
        showPanel();
    }

    private void showBusy(int text) {
        busy.setText(text);
        busy.setVisibility(View.VISIBLE);
    }

    private void hideBusy() {
        busy.setVisibility(View.GONE);
    }

    private void back() {
        if (enhancing != null) stopEnhancing();
        else if (object != null) cancelObject();
        else if (mask != null) closeMask();
        else finish();
    }

    @SuppressLint("GestureBackNavigation") // before Android 13; newer versions use AppWindow.onBack
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        back();
    }

    // ---- The edit ----

    private void draw() {
        if (photo == null) return;
        before = false;
        int shown = object != null ? edit.masks.indexOf(object) : mask != null && tinted ? edit.masks.indexOf(mask) : -1;
        view.setLook(new Develop.Look(edit, ratio, tool == Tool.CROP, shown));
    }

    /** Shows the photo as it came, but cropped the same, so that the two can be compared. */
    private void showBefore() {
        Edit plain = new Edit();
        plain.geometry = edit.geometry;
        view.setLook(new Develop.Look(plain, ratio, false, -1));
    }

    /** Keeps the edit and shows it. */
    private void changed() {
        commit();
        draw();
        showPanel();
    }

    /** Keeps the edit as it is now, as a step to undo. */
    private void commit() {
        String json = edit.toJson();
        if (!json.equals(history.get(step))) {
            history.subList(step + 1, history.size()).clear();
            history.add(json);
            if (history.size() > HISTORY) history.remove(0);
            step = history.size() - 1;
        }
        keep();
    }

    private void keep() {
        String json = history.get(step);
        work(() -> library.saveEdit(id, json));
        main.removeCallbacks(thumbnail);
        main.postDelayed(thumbnail, 400);
        undo.setEnabled(step > 0);
        redo.setEnabled(step < history.size() - 1);
        undo.setAlpha(undo.isEnabled() ? 1 : 0.3f);
        redo.setAlpha(redo.isEnabled() ? 1 : 0.3f);
    }

    private void go(int by) {
        stopEnhancing();
        step = Math.max(0, Math.min(history.size() - 1, step + by));
        cropRatio = 0; // the crop may have another shape now
        restore(history.get(step));
        keep();
        draw();
        showPanel();
    }

    /** Puts the edit back to a saved one. */
    private void restore(String json) {
        int open = mask == null ? -1 : edit.masks.indexOf(mask);
        try {
            edit = Edit.fromJson(json);
        } catch (JSONException e) {
            throw new IllegalStateException(e); // written by toJson
        }
        mask = open >= 0 && open < edit.masks.size() ? edit.masks.get(open) : null;
        uploadMasks();
    }

    private interface Work {
        void run() throws IOException;
    }

    private void work(Work work) {
        if (worker.isShutdown()) return;
        worker.execute(() -> {
            try {
                work.run();
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Save", e);
                main.post(() -> Toast.makeText(this, R.string.light_error_save, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void addSliders(LinearLayout list, float[] values) {
        for (Adjust adjust : Adjust.values()) {
            if (adjust.group != group || (mask != null && !adjust.local)) continue;
            int[] colors = adjust == Adjust.TEMP ? new int[] { 0xFF3B62D9, 0xFF8A8A8A, 0xFFE0C33A }
                    : adjust == Adjust.TINT ? new int[] { 0xFF3FA34D, 0xFF8A8A8A, 0xFFC04FC4 }
                    : adjust == Adjust.SATURATION || adjust == Adjust.VIBRANCE ? new int[] { 0xFF777777, 0xFFA8705F, 0xFFE2553D }
                    : adjust.max == 360
                    ? new int[] { 0xFFD94A4A, 0xFFD9D94A, 0xFF4AD94A, 0xFF4AD9D9, 0xFF4A4AD9, 0xFFD94AD9, 0xFFD94A4A }
                    : null;
            list.addView(new AdjustSlider(ui, this, getString(adjust.label), adjust.min, adjust.max,
                    adjust == Adjust.EXPOSURE ? 0.05f : 1, values[adjust.ordinal()], colors, (value, finished) -> {
                values[adjust.ordinal()] = value;
                tinted = false;
                draw();
                if (finished) commit();
            }));
        }
    }

    // ---- Auto Enhance ----

    private void addAuto(LinearLayout list) {
        TextView wish = ui.chip(getString(R.string.light_wish), false, () -> askWish(""));
        wish.setTextColor(LightUi.MUTED);
        wish.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams across = new LinearLayout.LayoutParams(-1, -2);
        across.setMargins(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4));
        list.addView(wish, across);
        if (history.get(step).equals(saidOf)) {
            TextView text = ui.label(said, 13, LightUi.TEXT);
            text.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4));
            list.addView(text);
        }
        LinearLayout styles = new LinearLayout(this);
        styles.setPadding(ui.dp(12), ui.dp(4), ui.dp(4), ui.dp(8));
        String[] names = getResources().getStringArray(R.array.light_styles);
        for (int i = 0; i < (SamModel.isSupported() ? names.length : 1); i++) { // only the 64-bit app has the model
            int which = i;
            addChip(styles, names[i], style == i && Arrays.equals(edit.values, enhanced), () -> enhance(which));
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(styles);
        list.addView(scroll);
        styles.post(() -> { // the panel is new after each choice: keep the chosen style in sight
            View chosen = styles.getChildAt(Math.min(style, styles.getChildCount() - 1));
            chosen.requestRectangleOnScreen(new Rect(0, 0, chosen.getWidth(), chosen.getHeight()), true);
        });
        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.dp(12), 0, ui.dp(4), ui.dp(4));
        addChip(row, getString(R.string.light_before), before, () -> {
            boolean show = !before;
            draw();
            if (show) showBefore();
            before = show;
            showPanel();
        });
        addChip(row, getString(R.string.light_reset), false, () -> {
            stopEnhancing();
            edit.values = new float[Adjust.COUNT];
            for (Edit.Mask each : edit.masks) each.values = new float[Adjust.COUNT]; // a wish may have changed them
            changed();
        });
        addChip(row, getString(R.string.light_revert), false, () -> {
            stopEnhancing();
            cropRatio = 0;
            restore(opened);
            changed();
        });
        list.addView(row);
        TextView note = ui.label(getString(R.string.light_enhance_note), 13, LightUi.MUTED);
        note.setLineSpacing(0, 1.25f);
        note.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8));
        list.addView(note);
    }

    private void enhance(int next) {
        if (enhancing == null && busy.getVisibility() == View.VISIBLE) return; // saving, or SAM 3 is searching
        Object mine = enhancing = new Object();
        showBusy(R.string.light_enhancing);
        float[] values = edit.values.clone();
        worker.execute(() -> {
            Bitmap small = Develop.small(photo, PhotoNet.SIDE, PhotoNet.SIDE);
            int[] pixels = new int[PhotoNet.SIDE * PhotoNet.SIDE];
            small.getPixels(pixels, 0, PhotoNet.SIDE, 0, 0, PhotoNet.SIDE, PhotoNet.SIDE);
            small.recycle();
            PhotoNet.Answer answer = null;
            if (SamModel.isSupported()) {
                try {
                    answer = PhotoNet.look(this, pixels, next);
                } catch (OrtException | IOException | RuntimeException e) {
                    Log.w(TAG, "Auto Enhance", e); // the photo is still corrected, without a style
                }
            }
            boolean ok = answer != null || next == 0;
            AutoEnhance.apply(pixels, answer, values);
            main.post(() -> {
                if (mine != enhancing || isDestroyed()) return;
                stopEnhancing();
                if (!ok) {
                    Toast.makeText(this, R.string.light_enhance_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                edit.values = values;
                enhanced = values.clone();
                style = next;
                changed();
            });
        });
    }

    // ---- Changing what the user asks for ----

    private void askWish(String text) {
        IosDialog dialog = new IosDialog(this).title(getString(R.string.light_wish_title)).message(R.string.light_wish_text)
                .input(getString(R.string.light_wish_hint), text, InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        dialog.cancel().button(R.string.light_wish_do, IosDialog.Style.STRONG, () -> {
            if (!dialog.text().isEmpty()) grant(dialog.text());
        }).show();
    }

    private void grant(String text) {
        if (busy.getVisibility() == View.VISIBLE) return; // saving, or SAM 3 is searching
        Prompt wish = Prompt.read(text);
        String missed = wish.unknown != null ? getString(R.string.light_wish_unknown, wish.unknown)
                : wish.open != null ? getString(R.string.light_wish_open, wish.open) : null;
        if (wish.steps.isEmpty()) {
            new IosDialog(this).title(missed != null ? missed : getString(R.string.light_wish_unclear))
                    .message(R.string.light_wish_words).cancel()
                    .button(R.string.light_sam_again, IosDialog.Style.STRONG, () -> askWish(text)).show();
            return;
        }
        if (missed != null) Toast.makeText(this, missed, Toast.LENGTH_LONG).show(); // the rest is done
        if (wish.auto) {
            enhance(0);
            return;
        }
        List<String> parts = new ArrayList<>(); // to find; the others have a mask already
        for (Prompt.Step each : wish.steps) {
            if (each.part != null && fileOf(each.part) == null && !parts.contains(each.part)) parts.add(each.part);
        }
        Runnable start = () -> {
            enhancing = new Object();
            findParts(parts, new HashMap<>(), found -> change(wish, found));
        };
        if (parts.isEmpty()) start.run();
        else withModel(SamModel.Pack.DESCRIBE, start);
    }

    /** Finds one part after the other. Nothing is changed before all are there, so that it can be cancelled. */
    private void findParts(List<String> parts, Map<String, byte[]> found, Consumer<Map<String, byte[]>> then) {
        if (parts.isEmpty()) {
            then.accept(found);
            return;
        }
        String part = parts.remove(0);
        find(part, data -> {
            if (data != null) found.put(part, data);
            findParts(parts, found, then);
        });
    }

    private void change(Prompt wish, Map<String, byte[]> found) {
        stopEnhancing();
        StringBuilder text = new StringBuilder();
        for (Prompt.Step each : wish.steps) {
            Edit.Mask into = null;
            if (each.part != null) {
                into = maskOf(each, found);
                if (into == null) continue; // not in the photo, or too many masks: the user was told
            }
            float[] values = into == null ? edit.values : into.values;
            float[] old = values.clone();
            each.addTo(values);
            StringBuilder changes = new StringBuilder();
            for (Adjust adjust : Adjust.values()) {
                int i = adjust.ordinal();
                if (values[i] == old[i] || adjust.max == 360) continue; // a hue's number says nothing
                changes.append(changes.length() == 0 ? "" : ", ").append(getString(adjust.label)).append(' ')
                        .append(AdjustSlider.text(values[i], adjust == Adjust.EXPOSURE));
            }
            if (changes.length() == 0) continue; // the sliders are at their ends
            text.append(text.length() == 0 ? "" : "\n").append(into == null ? getString(R.string.light_wish_photo) : into.name)
                    .append(": ").append(changes);
        }
        uploadMasks();
        if (text.length() > 0) {
            said = text.toString();
            saidOf = edit.toJson();
        }
        changed();
    }

    /** The picture of the mask that shows a part, or null when there is none yet. */
    private String fileOf(String part) {
        for (Edit.Mask each : edit.masks) {
            if (each.name.equalsIgnoreCase(part) || each.name.equalsIgnoreCase(getString(R.string.light_around, part))) return each.file;
        }
        return null;
    }

    /** The mask for a part or for everything around it: the one there is, or a new one. */
    private Edit.Mask maskOf(Prompt.Step from, Map<String, byte[]> found) {
        String file = fileOf(from.part);
        for (Edit.Mask each : edit.masks) if (each.file.equals(file) && each.inverted == from.around) return each;
        byte[] data = found.get(from.part);
        if (file == null && data == null) return null;
        if (edit.masks.size() >= Edit.MAX_MASKS) {
            Toast.makeText(this, getString(R.string.light_masks_full, Edit.MAX_MASKS), Toast.LENGTH_SHORT).show();
            return null;
        }
        Edit.Mask made = makeMask(from.around ? getString(R.string.light_around, from.part)
                : from.part.substring(0, 1).toUpperCase(Locale.getDefault()) + from.part.substring(1));
        made.inverted = from.around;
        if (file != null) {
            made.file = file;
        } else {
            pixels.put(made.file, data);
            work(() -> library.saveMask(id, made.file, data));
        }
        edit.masks.add(made);
        return made;
    }

    private void stopEnhancing() {
        if (enhancing == null) return;
        enhancing = null;
        selection++; // SAM 3 may still be searching for a part
        hideBusy();
    }

    // ---- Presets ----

    private void addPresets(LinearLayout list) {
        String[] names = getResources().getStringArray(R.array.light_presets);
        int columns = wide ? 3 : 4;
        LinearLayout row = null;
        for (int i = 0; i < Presets.count(); i++) {
            float[] values = Presets.values(i);
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setPadding(ui.dp(8), 0, ui.dp(8), 0);
                list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(8));
            boolean selected = Arrays.equals(values, edit.values);
            ImageView picture = new ImageView(this);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2));
            picture.setBackgroundColor(selected ? LightUi.ACCENT : LightUi.PANEL);
            item.addView(picture, new LinearLayout.LayoutParams(-1, ui.dp(72)));
            TextView name = ui.label(names[i], 12, selected ? 0xFFFFFFFF : LightUi.MUTED);
            name.setSingleLine(true);
            name.setPadding(0, ui.dp(5), 0, 0);
            item.addView(name);
            item.setOnClickListener(clicked -> {
                edit.values = values.clone();
                changed();
            });
            row.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
            Edit sample = new Edit();
            sample.values = values;
            sample.geometry = edit.geometry;
            view.render(new Develop.Look(sample, ratio, false, -1), ui.dp(96), picture::setImageBitmap);
        }
    }

    // ---- Crop ----

    private void showCrop() {
        boolean on = tool == Tool.CROP && photo != null;
        view.setCrop(on ? edit.geometry.crop : null, cropRatio / edit.geometry.frameRatio(ratio));
    }

    private void addCrop(LinearLayout list) {
        list.addView(new AdjustSlider(ui, this, getString(R.string.light_straighten), -45, 45, 0.25f, edit.geometry.angle, null,
                (value, finished) -> {
            edit.geometry.angle = value;
            draw();
            if (finished) commit();
        }));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        addChip(row, getString(R.string.light_rotate), false, () -> {
            edit.geometry.turn();
            if (cropRatio > 0) cropRatio = 1 / cropRatio;
            changed();
        });
        addChip(row, getString(R.string.light_flip), false, () -> {
            edit.geometry.mirror();
            changed();
        });
        addChip(row, getString(R.string.light_reset), false, () -> {
            edit.geometry = new Geometry();
            cropRatio = 0;
            changed();
        });
        list.addView(row);
        LinearLayout shapes = new LinearLayout(this);
        shapes.setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(8));
        float whole = edit.geometry.frameRatio(ratio);
        addShape(shapes, getString(R.string.light_crop_free), 0);
        addShape(shapes, getString(R.string.light_crop_original), whole);
        addShape(shapes, "1:1", 1);
        for (int[] each : new int[][] { { 5, 4 }, { 3, 2 }, { 16, 9 } }) {
            // lying or standing like the photo
            if (whole >= 1) addShape(shapes, each[0] + ":" + each[1], each[0] / (float) each[1]);
            else addShape(shapes, each[1] + ":" + each[0], each[1] / (float) each[0]);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(shapes);
        list.addView(scroll);
    }

    private void addShape(LinearLayout row, String name, float shape) {
        addChip(row, name, Math.abs(cropRatio - shape) < 0.001f, () -> {
            cropRatio = shape;
            if (shape > 0) edit.geometry.fitCrop(shape / edit.geometry.frameRatio(ratio));
            changed();
        });
    }

    private void addChip(LinearLayout row, String text, boolean selected, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(ui.dp(8));
        row.addView(ui.chip(text, selected, action), params);
    }

    // ---- Masks ----

    private void addMasks(LinearLayout list) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.dp(12), ui.dp(4), ui.dp(4), ui.dp(4));
        for (int i = 0; i < 2; i++) {
            boolean describe = i == 1;
            LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ui.dp(66), 1);
            half.setMarginEnd(ui.dp(8));
            View button = ui.tool(describe ? R.drawable.ic_light_describe : R.drawable.ic_light_object,
                    describe ? R.string.light_describe : R.string.light_object, true, LightUi.RAISED, () -> newMask(describe));
            button.setSelected(false);
            row.addView(button, half);
        }
        list.addView(row);
        for (Edit.Mask each : edit.masks) {
            LinearLayout item = new LinearLayout(this);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(ui.dp(16), ui.dp(6), ui.dp(8), ui.dp(6));
            ImageView picture = new ImageView(this);
            picture.setImageBitmap(maskPicture(each));
            picture.setScaleType(ImageView.ScaleType.FIT_XY);
            item.addView(picture, new LinearLayout.LayoutParams(ui.dp(44 * Math.min(1.4f, Math.max(0.7f, ratio))), ui.dp(44)));
            TextView name = ui.label(each.name, 15, LightUi.TEXT);
            name.setPadding(ui.dp(14), 0, 0, 0);
            item.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            item.setOnClickListener(clicked -> openMask(each));
            list.addView(item);
        }
        TextView note = ui.label(getString(edit.masks.isEmpty() ? R.string.light_masks_none : R.string.light_masks_note), 13, LightUi.MUTED);
        note.setLineSpacing(0, 1.25f);
        note.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        list.addView(note);
        if (model.hasAny()) {
            TextView delete = ui.label(getString(R.string.light_sam_delete), 13, LightUi.ACCENT);
            delete.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
            delete.setOnClickListener(clicked -> new IosDialog(this).title(getString(R.string.light_sam_delete))
                    .message(R.string.light_sam_delete_text).cancel()
                    .button(R.string.light_delete, IosDialog.Style.DESTRUCTIVE, () -> {
                        model.delete();
                        showPanel();
                    }).show());
            list.addView(delete);
        }
    }

    private Bitmap maskPicture(Edit.Mask from) {
        byte[] data = pixels.get(from.file);
        int side = 72;
        int[] small = new int[side * side];
        for (int i = 0; i < small.length && data != null; i++) {
            int value = data[(i / side) * 14 * MaskMath.FINE + (i % side) * 14] & 0xFF; // 1008 / 72 = 14
            small[i] = 0xFF000000 | (from.inverted ? 255 - value : value) * 0x010101;
        }
        return Bitmap.createBitmap(small, side, side, Bitmap.Config.ARGB_8888);
    }

    private void openMask(Edit.Mask next) {
        mask = next;
        tinted = true;
        group = Adjust.Group.LIGHT;
        showPanel();
        draw();
    }

    private void closeMask() {
        mask = null;
        showPanel();
        draw();
    }

    private void addMask(LinearLayout list) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.dp(4), 0, ui.dp(8), ui.dp(4));
        row.addView(ui.iconButton(R.drawable.ic_link_back, R.string.light_masks_all, this::closeMask));
        TextView name = ui.label(mask.name, 15, LightUi.TEXT);
        name.setSingleLine(true);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        addChip(row, getString(R.string.light_invert), mask.inverted, () -> {
            mask.inverted = !mask.inverted;
            tinted = true;
            commit();
            showPanel();
            draw();
        });
        row.addView(ui.iconButton(R.drawable.ic_light_delete, R.string.light_mask_delete, () -> {
            edit.masks.remove(mask);
            mask = null;
            uploadMasks();
            commit();
            showPanel();
            draw();
        }));
        list.addView(row);
        addSliders(list, mask.values);
    }

    /** Puts the masks' pixels together for the GPU, one per channel. */
    private void uploadMasks() {
        if (edit.masks.isEmpty()) {
            view.setMasks(null);
            return;
        }
        byte[] all = new byte[MaskMath.FINE * MaskMath.FINE * 4];
        for (int i = 0; i < edit.masks.size(); i++) {
            byte[] data = pixels.get(edit.masks.get(i).file);
            if (data != null) for (int j = 0; j < data.length; j++) all[j * 4 + i] = data[j];
        }
        ByteBuffer buffer = ByteBuffer.allocateDirect(all.length);
        buffer.put(all);
        view.setMasks(buffer);
    }

    // ---- Selecting with SAM 3 ----

    private void newMask(boolean describe) {
        if (edit.masks.size() >= Edit.MAX_MASKS) {
            Toast.makeText(this, getString(R.string.light_masks_full, Edit.MAX_MASKS), Toast.LENGTH_SHORT).show();
            return;
        }
        withModel(describe ? SamModel.Pack.DESCRIBE : SamModel.Pack.OBJECT, () -> {
            if (describe) askDescription();
            else startObject();
        });
    }

    /** Runs {@code then} once SAM 3 is on the device; asks to download it first. */
    private void withModel(SamModel.Pack pack, Runnable then) {
        if (!SamModel.isSupported()) {
            new IosDialog(this).title(getString(R.string.light_sam_title)).message(R.string.light_sam_32bit)
                    .button(R.string.settings_ok, IosDialog.Style.STRONG, null).show();
            return;
        }
        if (model.has(pack)) {
            withMemory(then);
            return;
        }
        String token = model.token();
        boolean metered = getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
        if (!token.isEmpty() && !metered) download(pack, then); // the license was accepted along with the token
        else askToDownload(pack, then, token, false);
    }

    private void askToDownload(SamModel.Pack pack, Runnable then, String token, boolean refused) {
        TextView text = ui.label((refused ? getString(R.string.light_sam_token_refused) + "\n\n" : "")
                + getString(R.string.light_sam_text, model.missingMb(pack)), 13, getColor(R.color.menu_text));
        text.setGravity(Gravity.CENTER);
        text.setLineSpacing(0, 1.15f);
        TextView get = ui.label(getString(R.string.light_sam_token_get), 13, LightUi.ACCENT);
        get.setGravity(Gravity.CENTER);
        get.setPadding(0, ui.dp(8), 0, ui.dp(8));
        get.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/settings/tokens")));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "huggingface.co/settings/tokens", Toast.LENGTH_LONG).show();
            }
        });
        IosDialog dialog = new IosDialog(this);
        dialog.title(getString(R.string.light_sam_title)).view(text)
                .input(getString(R.string.light_sam_token_hint), token, InputType.TYPE_TEXT_VARIATION_PASSWORD).view(get)
                .button(R.string.light_sam_download, IosDialog.Style.STRONG, () -> {
                    String typed = dialog.text();
                    if (!typed.isEmpty() && !SamModel.isToken(typed)) {
                        askToDownload(pack, then, typed, true);
                        return;
                    }
                    try {
                        model.setToken(typed);
                    } catch (IOException e) {
                        Log.w(TAG, "Can't keep the token", e); // most likely no storage, which the download reports
                    }
                    download(pack, then);
                })
                .button(R.string.light_sam_license, IosDialog.Style.PLAIN,
                        () -> showLicense(() -> askToDownload(pack, then, dialog.text(), refused)))
                .cancel().show();
    }

    private void showLicense(Runnable then) {
        String license;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(getAssets().open("light/SAM_LICENSE.txt"), StandardCharsets.UTF_8))) {
            license = reader.lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            throw new IllegalStateException(e); // it is in the app
        }
        new IosDialog(this).width(520).view(ui.label(license, 12, getColor(R.color.menu_text)))
                .button(R.string.settings_ok, IosDialog.Style.STRONG, then).show();
    }

    /** Shows how far something long has come, and keeps the screen on for it. */
    private final class Waiting {
        private final TextView text = ui.label("", 13, getColor(R.color.menu_text));
        private final ProgressBar bar = new ProgressBar(EditActivity.this, null, android.R.attr.progressBarStyleHorizontal);
        private final IosDialog dialog;

        /** @param cancel also runs when it is done */
        Waiting(int title, Runnable cancel) {
            text.setGravity(Gravity.CENTER);
            bar.setProgressTintList(ColorStateList.valueOf(LightUi.ACCENT));
            show(0, getString(R.string.light_sam_progress, 0));
            dialog = new IosDialog(EditActivity.this).title(getString(title)).view(text).view(bar).stay().cancel().onDismiss(() -> {
                cancel.run();
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }).show();
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        void show(int percent, String words) {
            text.setText(words);
            bar.setProgress(percent);
        }
    }

    private void download(SamModel.Pack pack, Runnable then) {
        Waiting waiting = new Waiting(R.string.light_sam_downloading, model::cancel);
        model.download(pack, new SamModel.Progress() {
            @Override public void onProgress(int percent) {
                waiting.show(percent, getString(R.string.light_sam_progress, percent));
            }

            @Override public void onDone(IOException error) {
                if (isDestroyed()) return;
                waiting.dialog.dismiss();
                if (error == null) {
                    withMemory(then);
                    return;
                }
                Log.w(TAG, "SAM 3 download", error);
                if (error instanceof SamModel.TokenRefused) {
                    askToDownload(pack, then, model.token(), true);
                    return;
                }
                new IosDialog(EditActivity.this).title(getString(R.string.light_sam_failed)).message(R.string.light_sam_failed_text)
                        .cancel().button(R.string.light_sam_again, IosDialog.Style.STRONG, () -> download(pack, then)).show();
            }
        });
    }

    private void withMemory(Runnable then) {
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(memory);
        if (sam != null || memory.availMem >= MEMORY_NEEDED) {
            then.run();
            return;
        }
        new IosDialog(this).title(getString(R.string.light_sam_memory)).message(R.string.light_sam_memory_text).cancel()
                .button(R.string.light_sam_anyway, IosDialog.Style.STRONG, then).show();
    }

    /** Lets SAM 3 look at the photo if it hasn't yet, then runs {@code then}, unless the selection ended meanwhile. */
    private void look(int mine, Runnable then) {
        if (sam == null) sam = new Sam3(this, model);
        showBusy(R.string.light_sam_looking);
        sam.look(photo, model.has(SamModel.Pack.DESCRIBE), () -> {
            if (mine == selection && !isDestroyed()) then.run();
        }, () -> samFailed(mine));
    }

    private void samFailed(int mine) {
        if (mine != selection || isDestroyed()) return;
        if (object != null) cancelObject();
        enhancing = null;
        hideBusy();
        new IosDialog(this).title(getString(R.string.light_sam_error)).message(R.string.light_sam_error_text)
                .button(R.string.settings_ok, IosDialog.Style.STRONG, null).show();
    }

    private Edit.Mask makeMask(String name) {
        Edit.Mask made = new Edit.Mask();
        made.name = name;
        long now = System.currentTimeMillis();
        do made.file = "mask_" + now++ + ".png"; while (pixels.containsKey(made.file)); // a wish can make several at once
        return made;
    }

    private void startObject() {
        object = makeMask(getString(R.string.light_object_name, edit.masks.size() + 1));
        pixels.put(object.file, new byte[MaskMath.FINE * MaskMath.FINE]);
        edit.masks.add(object);
        taps.clear();
        adding = true;
        uploadMasks();
        draw();
        look(++selection, () -> {
            hideBusy();
            showPanel();
            if (!taps.isEmpty()) select(); // tapped while it was looking
        });
        showPanel();
    }

    private void addSelecting(LinearLayout list) {
        TextView hint = ui.label(getString(R.string.light_object_hint), 14, LightUi.TEXT);
        hint.setLineSpacing(0, 1.25f);
        hint.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(10));
        list.addView(hint);
        LinearLayout mode = new LinearLayout(this);
        mode.setPadding(ui.dp(12), 0, ui.dp(4), ui.dp(10));
        addChip(mode, getString(R.string.light_tap_add), adding, () -> {
            adding = true;
            showPanel();
        });
        addChip(mode, getString(R.string.light_tap_remove), !adding, () -> {
            adding = false;
            showPanel();
        });
        list.addView(mode);
        LinearLayout end = new LinearLayout(this);
        end.setPadding(ui.dp(12), 0, ui.dp(4), 0);
        addChip(end, getString(R.string.settings_cancel), false, this::cancelObject);
        addChip(end, getString(R.string.light_tap_undo), false, () -> {
            if (taps.isEmpty()) return;
            taps.remove(taps.size() - 1);
            select();
        });
        addChip(end, getString(R.string.light_done), true, this::finishObject);
        if (busy.getVisibility() == View.VISIBLE) {
            end.getChildAt(2).setEnabled(false);
            end.getChildAt(2).setAlpha(0.4f);
        }
        list.addView(end);
    }

    private void tapObject(float x, float y) {
        if (!adding && taps.isEmpty()) return; // nothing to take away from
        taps.add(new Sam3.Tap(x, y, adding));
        select();
    }

    private void select() {
        view.setTaps(taps);
        if (busy.getVisibility() == View.VISIBLE) return; // still looking; it starts then
        int mine = ++selection;
        Edit.Mask into = object;
        if (taps.isEmpty()) {
            pixels.put(into.file, new byte[MaskMath.FINE * MaskMath.FINE]);
            uploadMasks();
            return;
        }
        sam.tap(new ArrayList<>(taps), data -> {
            if (mine != selection || isDestroyed()) return;
            pixels.put(into.file, data);
            uploadMasks();
            draw();
        }, () -> samFailed(mine));
    }

    private void cancelObject() {
        selection++;
        pixels.remove(object.file);
        object = null;
        hideBusy();
        restore(history.get(step));
        showPanel();
        draw();
    }

    private void finishObject() {
        if (taps.isEmpty()) {
            cancelObject();
            return;
        }
        // The last tap's answer may still be on its way: wait for it behind the others.
        int mine = ++selection;
        sam.tap(new ArrayList<>(taps), data -> {
            if (mine != selection || isDestroyed()) return;
            Edit.Mask done = object;
            object = null;
            pixels.put(done.file, data);
            keepMask(done);
        }, () -> samFailed(mine));
    }

    /** Saves a finished mask and opens its sliders. */
    private void keepMask(Edit.Mask done) {
        byte[] data = pixels.get(done.file);
        work(() -> library.saveMask(id, done.file, data));
        uploadMasks();
        commit();
        openMask(done);
    }

    private void askDescription() {
        IosDialog dialog = new IosDialog(this).title(getString(R.string.light_describe)).message(R.string.light_describe_text)
                .input(getString(R.string.light_describe_hint), "", InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        dialog.cancel().button(R.string.light_select, IosDialog.Style.STRONG, () -> {
            String text = dialog.text();
            if (!text.isEmpty()) describe(text);
        }).show();
    }

    private void describe(String text) {
        find(text, data -> {
            if (data == null || tool != Tool.MASKS || edit.masks.size() >= Edit.MAX_MASKS) return; // went on with something else
            Edit.Mask made = makeMask(text.substring(0, 1).toUpperCase(Locale.getDefault()) + text.substring(1));
            pixels.put(made.file, data);
            edit.masks.add(made);
            keepMask(made);
        });
    }

    /** Selects what {@code text} names. {@code then} gets null when the photo has none, which the user is told. */
    private void find(String text, Consumer<byte[]> then) {
        int mine = ++selection;
        look(mine, () -> {
            showBusy(R.string.light_sam_searching);
            sam.describe(text, data -> {
                if (mine != selection || isDestroyed()) return;
                hideBusy();
                if (data == null) Toast.makeText(this, getString(R.string.light_not_found, text), Toast.LENGTH_LONG).show();
                then.accept(data);
            }, () -> samFailed(mine));
        });
    }

    // ---- Saving a copy ----

    private void save() {
        if (photo == null || object != null || busy.getVisibility() == View.VISIBLE) return;
        showBusy(R.string.light_saving);
        export(this::store);
    }

    /** Gives the photo with its edit, in full size, or null if that fails. */
    private void export(Consumer<Bitmap> then) {
        Develop.Look look = new Develop.Look(edit, ratio, false, -1);
        worker.execute(() -> {
            try {
                Bitmap full = PhotoStore.decode(this, library.uri(id), Math.min(EXPORT_SIDE, view.maxSide()));
                main.post(() -> view.export(full, look, then));
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "Export", e);
                main.post(() -> then.accept(null));
            }
        });
    }

    /** Makes a larger copy: of the crop, with its edit. */
    private void upscale() {
        if (photo == null || object != null || busy.getVisibility() == View.VISIBLE) return;
        showBusy(R.string.light_upscale_preparing);
        export(picture -> {
            if (isDestroyed()) return;
            hideBusy();
            if (picture == null) Toast.makeText(this, R.string.light_upscale_failed, Toast.LENGTH_LONG).show();
            else askSize(picture);
        });
    }

    private void askSize(Bitmap picture) {
        int width = picture.getWidth();
        int height = picture.getHeight();
        boolean twice = Upscaler.fits(width, height, 2);
        boolean fourTimes = Upscaler.fits(width, height, 4);
        String words = !twice ? getString(R.string.light_upscale_large, width, height)
                : getString(R.string.light_upscale_text, width, height, width * 2, height * 2)
                + (fourTimes ? "\n" + getString(R.string.light_upscale_four, width * 4, height * 4) : "") + "\n\n" + getString(R.string.light_upscale_note);
        TextView text = ui.label(words, 13, getColor(R.color.menu_text));
        text.setGravity(Gravity.CENTER);
        text.setLineSpacing(0, 1.15f);
        IosDialog dialog = new IosDialog(this).title(getString(R.string.light_upscale)).view(text);
        if (!twice) {
            dialog.button(R.string.settings_ok, IosDialog.Style.STRONG, null).show();
            return;
        }
        if (!fourTimes) dialog.cancel();
        dialog.button(R.string.light_upscale_2, IosDialog.Style.STRONG, () -> upscale(picture, 2));
        if (fourTimes) dialog.button(R.string.light_upscale_4, IosDialog.Style.PLAIN, () -> upscale(picture, 4)).cancel();
        dialog.show();
    }

    private void upscale(Bitmap picture, int by) {
        AtomicBoolean stopped = upscaling = new AtomicBoolean();
        Waiting waiting = new Waiting(R.string.light_upscaling, () -> stopped.set(true));
        worker.execute(() -> {
            long start = SystemClock.elapsedRealtime();
            Bitmap large = null;
            try {
                large = Upscaler.enlarge(this, picture, by, (done, all) -> {
                    if (done > 0) {
                        long left = (SystemClock.elapsedRealtime() - start) * (all - done) / done;
                        int percent = 100 * done / all;
                        main.post(() -> waiting.show(percent, getString(R.string.light_upscale_progress, percent, DateUtils.formatElapsedTime(left / 1000 + 1))));
                    }
                    return !stopped.get();
                });
                if (large != null) Log.i(TAG, "Upscaled " + picture.getWidth() + " x " + picture.getHeight() + " in " + (SystemClock.elapsedRealtime() - start) + " ms");
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "Upscale", e);
            }
            Bitmap result = large;
            main.post(() -> {
                if (stopped.get()) return;
                waiting.dialog.dismiss();
                if (result == null) {
                    Toast.makeText(this, R.string.light_upscale_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                showBusy(R.string.light_saving);
                store(result);
            });
        });
    }

    private void store(Bitmap picture) {
        if (picture == null) {
            saved(false);
            return;
        }
        String name = "LunaLight_" + id + "_" + System.currentTimeMillis() / 1000 + ".jpg";
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) { // older versions want a permission for the gallery: ask where instead
            toSave = picture;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/jpeg").putExtra(Intent.EXTRA_TITLE, name), REQUEST_SAVE);
            return;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LunaLight");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        worker.execute(() -> {
            ContentResolver resolver = getContentResolver();
            Uri uri = null;
            boolean ok = false;
            try {
                uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                ok = write(uri, picture);
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                if (ok) resolver.update(uri, values, null, null);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Export", e);
                ok = false;
            }
            if (!ok && uri != null) resolver.delete(uri, null, null);
            boolean result = ok;
            main.post(() -> saved(result));
        });
    }

    private boolean write(Uri uri, Bitmap picture) throws IOException {
        if (uri == null) return false;
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            return out != null && picture.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_SAVE) return;
        Bitmap picture = toSave;
        toSave = null;
        if (result != RESULT_OK || data == null || picture == null) {
            hideBusy();
            return;
        }
        worker.execute(() -> {
            boolean ok = false;
            try {
                ok = write(data.getData(), picture);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Export", e);
            }
            boolean written = ok;
            main.post(() -> saved(written));
        });
    }

    private void saved(boolean ok) {
        if (isDestroyed()) return;
        hideBusy();
        Toast.makeText(this, ok ? R.string.light_saved : R.string.light_error_save, Toast.LENGTH_SHORT).show();
    }

    // ---- Life ----

    @Override protected void onResume() {
        super.onResume();
        view.onResume();
    }

    @Override protected void onPause() {
        super.onPause();
        view.onPause();
    }

    /** In the background, what SAM 3 knows of the photo (about 100 MB) goes; it looks again when needed. */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND && !worker.isShutdown()) {
            worker.execute(() -> {
                try {
                    PhotoNet.close();
                } catch (OrtException e) {
                    Log.w(TAG, "Close", e);
                }
            });
        }
        if (level < TRIM_MEMORY_BACKGROUND || sam == null || object != null || busy.getVisibility() == View.VISIBLE) return;
        sam.close();
        sam = null;
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(thumbnail);
        model.cancel();
        upscaling.set(true);
        if (sam != null) sam.close();
        Edit last;
        try {
            last = Edit.fromJson(history.get(step));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        if (isFinishing()) worker.execute(() -> library.deleteUnusedMasks(id, last));
        worker.shutdown();
    }
}
