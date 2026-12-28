package io.github.focus098xdd.luna.camera;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.ui.AppWindow;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/**
 * LunaCamera: photos and films with the controls of a film camera. The values stand along the top; touching one opens a
 * ruler for it. {@link CameraEngine} runs the camera, {@link Viewfinder} shows it.
 */
public final class CameraActivity extends Activity implements CameraEngine.Listener, Viewfinder.Listener {
    static final int ACCENT = 0xFF4C9BFF;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xFFC2C2C2;
    private static final int RED = 0xFFE5342B;
    private static final int BAR = 0xA6000000;
    private static final int PANEL = 0xFA161616;
    private static final int RAISED = 0xFF333333;
    private static final int REQUEST_PERMISSIONS = 1;
    private static final int REQUEST_LUT = 2;
    private static final int LARGEST_LUT = 20 << 20;
    private static final int[] WHITES = { 3200, 4000, 5600, 6500, 7500 };
    private static final int KELVIN_STEP = 50;
    private static final int[] ZEBRAS = { 70, 75, 80, 85, 90, 95, 100 };
    private static final int[] SAFE_AREAS = { 0, 80, 90, 95 };

    /** The values along the top. */
    private enum Dial {
        LENS(R.string.camera_lens), FPS(R.string.camera_fps), SHUTTER(R.string.camera_shutter), IRIS(R.string.camera_iris),
        ISO(R.string.camera_iso), WHITE(R.string.camera_white), TINT(R.string.camera_tint), FOCUS(R.string.camera_focus);

        final int name;

        Dial(int name) {
            this.name = name;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AudioMeter audio = new AudioMeter();
    private final Map<Dial, TextView[]> dials = new EnumMap<>(Dial.class);
    private SettingsUi ui;
    private Settings settings;
    private CameraEngine engine;
    private List<Lens> lenses = new ArrayList<>();
    private Lens lens;
    private Lut lut;
    private SurfaceTexture texture;
    private CameraEngine.Readings now = new CameraEngine.Readings();
    private boolean hevc;
    private boolean resumed;
    private boolean asked;
    private boolean hidden;
    /** SystemClock.elapsedRealtime when the film began, or 0. */
    private long since;
    private Uri lastShot;
    private Bitmap lastPicture;

    private FrameLayout root;
    private Viewfinder finder;
    private GuidesView guides;
    private FrameLayout hud;
    private final List<View> bars = new ArrayList<>();
    private MetersView meters;
    private TextView timecode;
    private TextView info;
    private ImageView thumbnail;
    private ShutterButton shutter;
    private View message;
    private View panel;
    /** The value whose ruler is open, or null. */
    private Dial open;
    private boolean settingsOpen;
    private int settingsScroll;

    private final DisplayManager.DisplayListener turned = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }

        @Override public void onDisplayRemoved(int id) { }

        @Override public void onDisplayChanged(int id) { // from one landscape to the other nothing else is told
            finder.setDisplay(display());
        }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        Configuration dark = new Configuration(); // always, so that the picture is judged against black
        dark.uiMode = (base.getResources().getConfiguration().uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
        applyOverrideConfiguration(dark);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        asked = state != null;
        ui = new SettingsUi(this);
        settings = Settings.load(this);
        hevc = Lens.hasHevc();
        settings.hevc &= hevc;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        finder = new Viewfinder(this, settings.copy(), this);
        root.addView(finder, new FrameLayout.LayoutParams(-1, -1));
        guides = new GuidesView(this, finder, settings);
        listenToFingers();
        root.addView(guides, new FrameLayout.LayoutParams(-1, -1));
        hud = new FrameLayout(this);
        root.addView(hud, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets edge = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            hud.setPadding(edge.left, edge.top, edge.right, edge.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        engine = new CameraEngine(this, finder, this);
        AppWindow.onBack(this, this::back);
        findLenses();
        loadLut();
        build();
        String last = Settings.preferences(this).getString("last", null);
        if (last != null) showLast(Uri.parse(last));
    }

    private void findLenses() {
        try {
            lenses = Lens.all(getSystemService(CameraManager.class));
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(CameraEngine.TAG, "Cameras", e);
        }
        if (lenses.isEmpty()) return;
        lens = lenses.get(0);
        for (Lens each : lenses) if (each.id.equals(settings.lens)) lens = each;
        fitToLens();
    }

    /** Changes what this lens can't do. */
    private void fitToLens() {
        settings.lens = lens.id;
        List<Integer> heights = lens.heights();
        if (heights.isEmpty()) settings.video = false; // photos only
        else if (!heights.contains(settings.height)) settings.height = heights.contains(1080) ? 1080 : heights.get(0);
        List<Integer> rates = lens.rates(settings.height);
        if (!rates.isEmpty() && !rates.contains(settings.fps)) settings.fps = rates.contains(30) ? 30 : rates.get(0);
        settings.zoom = Math.max(lens.minZoom, Math.min(lens.maxZoom, settings.zoom));
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        WindowInsetsControllerCompat system = WindowCompat.getInsetsController(getWindow(), root);
        system.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        system.hide(WindowInsetsCompat.Type.systemBars());
        getSystemService(DisplayManager.class).registerDisplayListener(turned, main);
        finder.setDisplay(display());
        finder.onResume();
        if (!has(Manifest.permission.CAMERA) && !asked) {
            asked = true;
            List<String> wanted = new ArrayList<>(List.of(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO));
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) wanted.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            requestPermissions(wanted.toArray(new String[0]), REQUEST_PERMISSIONS);
        }
        changed();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        engine.close();
        finder.onPause();
        audio.stop();
        getSystemService(DisplayManager.class).unregisterDisplayListener(turned);
        settings.save(this);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        engine.destroy();
        worker.shutdown();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        finder.setDisplay(display());
        build();
    }

    @SuppressWarnings("deprecation") // getDisplay() needs Android 11
    private int display() {
        return getWindowManager().getDefaultDisplay().getRotation();
    }

    private boolean has(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        changed();
    }

    @SuppressLint("GestureBackNavigation") // before Android 13; newer versions use AppWindow.onBack
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        back();
    }

    private void back() {
        if (open != null || settingsOpen) closePanel();
        else finish();
    }

    // ---- Settings and the camera ----

    /** Call after every change of a setting. */
    private void changed() {
        guides.settings = settings;
        guides.invalidate();
        finder.setSettings(settings.copy());
        boolean allowed = has(Manifest.permission.CAMERA);
        if (resumed && allowed && lens != null && texture != null) engine.use(settings.copy(), lens, lut, texture);
        boolean sound = settings.video && settings.audio && allowed && has(Manifest.permission.RECORD_AUDIO);
        if (resumed && sound) audio.start();
        else audio.stop();
        meters.setSound(sound);
        showMessage(lens == null ? R.string.camera_none : allowed ? 0 : R.string.camera_permission);
        show();
    }

    private int turn() {
        return Framing.rotation(lens.orientation, display() * 90, lens.front);
    }

    private void press() {
        if (!resumed || lens == null || texture == null || !has(Manifest.permission.CAMERA)) return;
        shutter.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (!settings.video) {
            engine.takePhoto(turn());
        } else if (since != 0) {
            engine.endFilm();
        } else {
            closePanel();
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LOCKED); // the file has one way up
            engine.startFilm(turn(), settings.audio && has(Manifest.permission.RECORD_AUDIO));
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN && code != KeyEvent.KEYCODE_CAMERA) return super.onKeyDown(code, event);
        if (event.getRepeatCount() == 0) press();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) { // or the volume's own panel comes
        return code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || super.onKeyUp(code, event);
    }

    // ---- What the camera tells ----

    @Override public void onTexture(SurfaceTexture texture) {
        this.texture = texture;
        changed();
    }

    @Override public void onMeasured(int[] bins, float brightness) {
        if (!resumed) return;
        if (!hidden) meters.setBins(bins);
        engine.measured(brightness);
    }

    @Override public void onReadings(CameraEngine.Readings readings) {
        now = readings;
        if (guides.aim() != 0) guides.setAim(readings.aim);
        show();
    }

    @Override public void onRecording(long since) {
        this.since = since;
        if (since == 0) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        build();
        main.removeCallbacks(tick);
        if (since != 0) main.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            showTime();
            main.postDelayed(this, 40);
        }
    };

    @Override public void onTaken() {
        guides.blink();
    }

    @Override public void onSaved(Uri uri, boolean video) {
        Settings.preferences(this).edit().putString("last", uri.toString()).apply();
        showLast(uri);
    }

    @Override public void onProblem(int message) {
        if (since == 0) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        if (resumed) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void showLast(Uri uri) {
        if (worker.isShutdown()) return;
        worker.execute(() -> {
            Bitmap picture = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) picture = getContentResolver().loadThumbnail(uri, new Size(192, 192), null);
            } catch (IOException | RuntimeException e) {
                return; // deleted since
            }
            Bitmap shown = picture;
            main.post(() -> {
                lastShot = uri;
                lastPicture = shown;
                showThumbnail();
            });
        });
    }

    private void openLast() {
        if (lastShot == null) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, lastShot).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.camera_no_gallery, Toast.LENGTH_LONG).show();
        }
    }

    // ---- Fingers on the picture ----

    @SuppressLint("ClickableViewAccessibility") // everything here can also be done with the rulers
    private void listenToFingers() {
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent event) {
                if (open != null || settingsOpen) closePanel();
                else aim(event, false);
                return true;
            }

            @Override public void onLongPress(MotionEvent event) {
                guides.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                aim(event, true);
            }

            @Override public boolean onFling(MotionEvent from, MotionEvent to, float vx, float vy) {
                if (Math.abs(vy) < Math.abs(vx) * 2) return false;
                hidden = !hidden;
                closePanel();
                for (View each : bars) each.setVisibility(hidden ? View.GONE : View.VISIBLE);
                return true;
            }
        });
        ScaleGestureDetector pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                if (lens == null) return false;
                settings.zoom = Math.max(lens.minZoom, Math.min(lens.maxZoom, settings.zoom * detector.getScaleFactor()));
                changed();
                return true;
            }

            @Override public void onScaleEnd(ScaleGestureDetector detector) {
                if (open == Dial.LENS) openDial(Dial.LENS);
            }
        });
        guides.setOnTouchListener((view, event) -> {
            pinch.onTouchEvent(event);
            if (!pinch.isInProgress()) gestures.onTouchEvent(event);
            return true;
        });
    }

    private void aim(MotionEvent event, boolean lock) {
        RectF at = finder.picture();
        if (lens == null || !at.contains(event.getX(), event.getY())) return;
        guides.aimAt(event.getX(), event.getY(), lock);
        engine.aim((event.getX() - at.left) / at.width(), (event.getY() - at.top) / at.height(), turn(), lock);
        if (lock) Toast.makeText(this, R.string.camera_locked, Toast.LENGTH_SHORT).show();
    }

    // ---- The display ----

    private boolean isWide() {
        Configuration config = getResources().getConfiguration();
        return config.screenWidthDp > config.screenHeightDp;
    }

    /** Lays everything out anew, for how the device is held and what it does. */
    private void build() {
        boolean wide = isWide();
        hud.removeAllViews();
        bars.clear();
        dials.clear();
        panel = null;
        message = null;
        int side = ui.dp(wide ? 92 : 0);

        // The values
        timecode = label("", wide ? 20 : 17, TEXT);
        timecode.setFontFeatureSettings("tnum");
        timecode.setGravity(Gravity.CENTER);
        LinearLayout top = row();
        top.setBackgroundColor(BAR);
        for (Dial each : Dial.values()) {
            if (wide && each == Dial.ISO) top.addView(timecode, new LinearLayout.LayoutParams(ui.dp(150), -1));
            top.addView(dial(each), new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        }
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        if (!wide) {
            timecode.setBackgroundColor(BAR);
            head.addView(timecode, new LinearLayout.LayoutParams(-1, ui.dp(28)));
        }
        head.addView(top, new LinearLayout.LayoutParams(-1, ui.dp(48)));
        FrameLayout.LayoutParams above = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        above.rightMargin = side;
        addBar(head, above);

        // The aids and the meters
        LinearLayout tools = row();
        addTools(tools);
        HorizontalScrollView toolScroll = new HorizontalScrollView(this);
        toolScroll.setHorizontalScrollBarEnabled(false);
        toolScroll.addView(tools);
        meters = new MetersView(this, audio);
        meters.setContentDescription(getString(R.string.camera_meters));
        info = label("", 12, TEXT);
        info.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        LinearLayout measures = row();
        measures.addView(meters, new LinearLayout.LayoutParams(0, ui.dp(36), 1));
        LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(-2, -1);
        rest.leftMargin = ui.dp(12);
        measures.addView(info, rest);
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setBackgroundColor(BAR);
        foot.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6));
        foot.addView(toolScroll, wide ? new LinearLayout.LayoutParams(0, ui.dp(40), 1.2f) : new LinearLayout.LayoutParams(-1, ui.dp(40)));
        LinearLayout.LayoutParams beside = wide ? new LinearLayout.LayoutParams(0, ui.dp(40), 1) : new LinearLayout.LayoutParams(-1, ui.dp(40));
        if (wide) beside.leftMargin = ui.dp(12);
        else beside.topMargin = ui.dp(4);
        foot.addView(measures, beside);
        FrameLayout.LayoutParams below = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        below.rightMargin = side;
        below.bottomMargin = wide ? 0 : ui.dp(128);
        addBar(foot, below);

        // The buttons
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        buttons.setBackgroundColor(BAR); // they can lie over the picture
        shutter = new ShutterButton(this);
        shutter.setOnClickListener(view -> press());
        thumbnail = new ImageView(this);
        thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbnail.setContentDescription(getString(R.string.camera_last));
        thumbnail.setOnClickListener(view -> openLast());
        thumbnail.setClipToOutline(true);
        View gear = iconButton(R.drawable.ic_menu_settings, R.string.camera_settings, () -> {
            if (settingsOpen) closePanel();
            else openSettings();
        });
        gear.setVisibility(since == 0 ? View.VISIBLE : View.INVISIBLE); // they would end the film
        LinearLayout mode = new LinearLayout(this);
        mode.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        mode.setGravity(Gravity.CENTER);
        if (since != 0) {
            mode.addView(chip(getString(R.string.camera_photo_now), false, () -> engine.takePhoto(turn())));
        } else {
            boolean films = lens != null && !lens.heights().isEmpty();
            addChip(mode, getString(R.string.camera_photo), !settings.video, () -> setVideo(false));
            if (films) addChip(mode, getString(R.string.camera_video), settings.video, () -> setVideo(true));
        }
        LinearLayout.LayoutParams small = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        LinearLayout.LayoutParams large = new LinearLayout.LayoutParams(ui.dp(72), ui.dp(72));
        if (wide) {
            buttons.addView(gear, small);
            buttons.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            buttons.addView(mode);
            buttons.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            buttons.addView(shutter, large);
            buttons.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            buttons.addView(thumbnail, small);
            buttons.setPadding(0, ui.dp(6), 0, ui.dp(12));
            hud.addView(buttons, new FrameLayout.LayoutParams(side, -1, Gravity.END));
        } else {
            LinearLayout line = row();
            line.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            line.addView(thumbnail, small);
            line.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            line.addView(shutter, large);
            line.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            line.addView(gear, small);
            line.addView(space(), new LinearLayout.LayoutParams(0, 0, 1));
            buttons.setOrientation(LinearLayout.VERTICAL);
            buttons.addView(mode, new LinearLayout.LayoutParams(-1, ui.dp(44)));
            buttons.addView(line, new LinearLayout.LayoutParams(-1, ui.dp(84)));
            hud.addView(buttons, new FrameLayout.LayoutParams(-1, ui.dp(128), Gravity.BOTTOM));
        }
        for (View each : bars) each.setVisibility(hidden ? View.GONE : View.VISIBLE);
        showThumbnail();
        changed();
        if (settingsOpen) openSettings();
        else if (open != null) openDial(open);
    }

    private void addBar(View bar, FrameLayout.LayoutParams at) {
        bars.add(bar);
        hud.addView(bar, at);
    }

    private void addTools(LinearLayout tools) {
        addTool(tools, R.string.camera_zebra, settings.zebra, () -> settings.zebra = !settings.zebra);
        addTool(tools, R.string.camera_peaking, settings.peaking, () -> settings.peaking = !settings.peaking);
        addTool(tools, R.string.camera_false_color, settings.falseColor, () -> settings.falseColor = !settings.falseColor);
        addTool(tools, R.string.camera_guides, settings.guides, () -> settings.guides = !settings.guides);
        addTool(tools, R.string.camera_grid, settings.grid != 0, () -> settings.grid = settings.grid == 0 ? 1 : 0);
        if (since == 0 || !settings.bakeLut) addTool(tools, R.string.camera_lut, settings.lut, () -> settings.lut = !settings.lut); // it can't change within a film
        if (lens != null && lens.flash) {
            if (settings.video) addTool(tools, R.string.camera_light, settings.flash != 0, () -> settings.flash = settings.flash == 0 ? 1 : 0);
            else addTool(tools, new int[] { R.string.camera_flash_off, R.string.camera_flash_on, R.string.camera_flash_auto }[settings.flash],
                    settings.flash != 0, () -> settings.flash = (settings.flash + 2) % 3);
        }
    }

    private void addTool(LinearLayout tools, int name, boolean on, Runnable toggle) {
        addChip(tools, getString(name), on, () -> {
            toggle.run();
            tools.removeAllViews();
            addTools(tools);
            changed();
        });
    }

    private void setVideo(boolean video) {
        if (settings.video == video) return;
        settings.video = video;
        settings.flash = 0;
        if (!hasRuler(open)) open = null;
        build();
    }

    // ---- The values ----

    private View dial(Dial dial) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER);
        TextView name = label("", 9.5f, MUTED);
        TextView value = label("", isWide() ? 15 : 12.5f, TEXT);
        value.setFontFeatureSettings("tnum");
        value.setPadding(0, ui.dp(3), 0, 0);
        for (TextView each : new TextView[] { name, value }) {
            each.setSingleLine(true);
            view.addView(each, new LinearLayout.LayoutParams(-2, -2));
        }
        if (dial != Dial.IRIS) { // phones have only one opening
            view.setBackground(touch(0, 6));
            view.setOnClickListener(tapped -> {
                if (open == dial) closePanel();
                else openDial(dial);
            });
        }
        dials.put(dial, new TextView[] { name, value });
        return view;
    }

    /** Writes what is set, or what the camera chose. */
    private void show() {
        for (Dial each : Dial.values()) {
            boolean automatic = each == Dial.SHUTTER && settings.autoShutter || each == Dial.ISO && settings.autoIso
                    || (each == Dial.WHITE || each == Dial.TINT) && settings.autoWhite || each == Dial.FOCUS && settings.autoFocus;
            TextView[] texts = dials.get(each);
            String name = getString(each.name);
            set(texts[0], automatic ? getString(R.string.camera_automatic, name) : name);
            texts[0].setTextColor(open == each ? ACCENT : MUTED);
            set(texts[1], value(each));
            ((View) texts[0].getParent()).setVisibility(each == Dial.FPS && !settings.video ? View.GONE : View.VISIBLE);
        }
        String format;
        if (settings.video) {
            long free = Environment.getExternalStorageDirectory().getUsableSpace();
            int rate = Framing.bitrate(settings.height * 16 / 9, settings.height, settings.fps, settings.hevc, settings.quality);
            format = height(settings.height) + " · " + (settings.hevc ? "HEVC" : "H.264") + "\n"
                    + getString(R.string.camera_minutes, free * 8 / rate / 60);
        } else {
            Size size = lens == null ? new Size(0, 0) : lens.photo();
            format = String.format(Locale.getDefault(), "%.0f MP", size.getWidth() * size.getHeight() / 1e6)
                    + "\n" + (settings.raw && lens != null && lens.raw ? "JPEG + DNG" : "JPEG");
        }
        boolean lost = since != 0 && now.dropped > 0;
        set(info, lost ? getResources().getQuantityString(R.plurals.camera_dropped, now.dropped, now.dropped) : format);
        info.setTextColor(lost ? RED : TEXT);
        showTime();
    }

    private void showTime() {
        set(timecode, settings.video ? Framing.timecode(since == 0 ? 0 : (SystemClock.elapsedRealtime() - since) * 1_000_000, settings.fps)
                : getString(R.string.camera_photo));
        timecode.setTextColor(since != 0 ? RED : TEXT);
    }

    /** Only when it is new: a text that is set again is laid out again. */
    private static void set(TextView view, CharSequence text) {
        if (!text.toString().contentEquals(view.getText())) view.setText(text);
    }

    private static String height(int height) {
        return height == 4320 ? "8K" : height == 2160 ? "4K" : height + "p";
    }

    private String value(Dial dial) {
        if (lens == null) return "–";
        switch (dial) {
            case LENS: return settings.zoom == 1 ? lensName(lens) : zoom(settings.zoom);
            case FPS: return String.valueOf(settings.fps);
            case SHUTTER:
                long nanos = settings.autoShutter ? now.nanos : settings.shutter();
                if (nanos == 0) return "–";
                return settings.video && !settings.showSpeed ? Exposure.angle(Math.min(360, nanos * 360.0 * settings.fps / 1e9)) : Exposure.speed(nanos);
            case IRIS: return now.aperture == 0 ? "–" : String.format(Locale.getDefault(), "f/%.1f", now.aperture);
            case ISO:
                int iso = settings.autoIso ? now.iso : lens.iso == null ? settings.iso : lens.iso.clamp(settings.iso);
                return iso == 0 ? "–" : iso + (settings.ev == 0 || !settings.autoIso ? "" : settings.ev > 0 ? "+" : "−");
            case WHITE:
                int kelvin = settings.autoWhite || lens.balance == null ? now.kelvin : settings.kelvin;
                return kelvin == 0 ? getString(settings.autoWhite ? R.string.camera_auto : R.string.camera_lock) : kelvin + "K";
            case TINT: return lens.balance == null ? "–" : String.valueOf(settings.autoWhite ? now.tint : settings.tint);
            default: return settings.autoFocus ? getString(R.string.camera_auto) : String.format(Locale.getDefault(), "%.2f", settings.focus);
        }
    }

    private String lensName(Lens lens) {
        return lens.front ? getString(R.string.camera_front) : lens.millimeters == 0 ? getString(R.string.camera_back) : lens.millimeters + "mm";
    }

    private static String zoom(float zoom) {
        return String.format(Locale.getDefault(), "%.1f×", zoom);
    }

    private boolean hasRuler(Dial dial) {
        return dial != Dial.FPS || settings.video;
    }

    /** Opens the ruler for one value. */
    private void openDial(Dial dial) {
        if (lens == null) return;
        removePanel();
        open = dial;
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(shape(PANEL, 12));
        sheet.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        sheet.setClickable(true); // the picture behind it isn't touched
        LinearLayout chips = row();
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(chips);
        View ruler = null;
        int note = 0;
        switch (dial) {
            case LENS: ruler = lensDial(chips); break;
            case FPS:
                if (since != 0) note = R.string.camera_not_now;
                else for (int each : lens.rates(settings.height)) pick(chips, String.valueOf(each), settings.fps == each, () -> settings.fps = each);
                break;
            case SHUTTER:
                if (lens.manual) ruler = shutterDial(chips);
                else note = R.string.camera_only_auto;
                break;
            case ISO: ruler = isoDial(chips); break;
            case WHITE: case TINT: ruler = whiteDial(chips, dial); break;
            default:
                pick(chips, getString(R.string.camera_auto), settings.autoFocus, () -> settings.autoFocus = true);
                if (lens.nearest == 0) {
                    note = R.string.camera_only_auto;
                    break;
                }
                String[] places = new String[101];
                for (int i = 0; i <= 100; i++) places[i] = i == 0 ? "∞" : String.format(Locale.getDefault(), "%.2f", i / 100f);
                float at = settings.autoFocus ? Math.max(0, now.focus) : settings.focus;
                ruler = ruler(dial, places, 10, Math.round(at * 100), i -> {
                    settings.autoFocus = false;
                    settings.focus = i / 100f;
                    guides.setAim(0);
                    engine.release();
                });
        }
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, chips.getChildCount() == 0 ? 0 : ui.dp(40)));
        if (note != 0) {
            TextView text = label(getString(note), 13, MUTED);
            text.setPadding(ui.dp(4), ui.dp(12), ui.dp(4), ui.dp(8));
            sheet.addView(text);
        }
        if (ruler != null) {
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, ui.dp(44));
            under.topMargin = ui.dp(10);
            sheet.addView(ruler, under);
        }
        boolean wide = isWide();
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(wide ? Math.min(ui.dp(560), hud.getWidth() - ui.dp(116)) : -1, -2,
                Gravity.BOTTOM | (wide ? Gravity.START : Gravity.CENTER_HORIZONTAL));
        at.setMargins(ui.dp(12), 0, ui.dp(12), hidden ? ui.dp(wide ? 12 : 136) : ui.dp(wide ? 60 : 232));
        panel = sheet;
        hud.addView(sheet, at);
        show();
    }

    /** One of a few values; the panel shows then that it is chosen. */
    private void pick(LinearLayout chips, String name, boolean selected, Runnable action) {
        addChip(chips, name, selected, () -> {
            action.run();
            changed();
            openDial(open);
        });
    }

    private RulerView ruler(Dial dial, String[] values, int every, int selected, IntConsumer action) {
        return new RulerView(this, typeface(), getString(dial.name), values, every, selected, i -> {
            boolean wasAutomatic = settings.autoFocus || settings.autoIso || settings.autoShutter || settings.autoWhite;
            action.accept(i);
            changed();
            boolean automatic = settings.autoFocus || settings.autoIso || settings.autoShutter || settings.autoWhite;
            if (wasAutomatic != automatic || dial != Dial.LENS) markChips(dial);
        });
    }

    /** Takes the mark off "Auto" and the presets once the ruler is pulled; the ruler itself stays under the finger. */
    private void markChips(Dial dial) {
        if (panel == null) return;
        LinearLayout chips = (LinearLayout) ((HorizontalScrollView) ((LinearLayout) panel).getChildAt(0)).getChildAt(0);
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView chip = (TextView) chips.getChildAt(i);
            boolean auto = chip.getText().toString().equals(getString(R.string.camera_auto));
            boolean on = auto && (dial == Dial.SHUTTER && settings.autoShutter || dial == Dial.ISO && settings.autoIso);
            mark(chip, on);
        }
    }

    private View lensDial(LinearLayout chips) {
        if (since == 0) for (Lens each : lenses) {
            pick(chips, lensName(each), each == lens, () -> {
                lens = each;
                settings.zoom = 1;
                settings.autoFocus = true;
                fitToLens();
                now = new CameraEngine.Readings();
                main.post(this::build); // it may have other tools
            });
        }
        if (lens.maxZoom <= lens.minZoom) return null;
        if (since != 0 || lens.minZoom != 1) pick(chips, zoom(lens.minZoom), settings.zoom == lens.minZoom, () -> settings.zoom = lens.minZoom);
        for (float each : new float[] { 1, 2, 5, 10 }) {
            if (each <= lens.minZoom || each > lens.maxZoom) continue;
            pick(chips, zoom(each), Math.abs(settings.zoom - each) < 0.05f, () -> settings.zoom = each);
        }
        int count = Math.round((lens.maxZoom - lens.minZoom) * 10) + 1;
        String[] zooms = new String[count];
        for (int i = 0; i < count; i++) zooms[i] = zoom(lens.minZoom + i / 10f);
        return ruler(Dial.LENS, zooms, 10, Math.round((settings.zoom - lens.minZoom) * 10), i -> settings.zoom = Math.min(lens.maxZoom, lens.minZoom + i / 10f));
    }

    private View shutterDial(LinearLayout chips) {
        pick(chips, getString(R.string.camera_auto), settings.autoShutter, () -> settings.autoShutter = true);
        if (settings.video && !settings.showSpeed) {
            for (float each : new float[] { 90, 180, 360 }) pick(chips, Exposure.angle(each), !settings.autoShutter && settings.angle == each, () -> setAngle(each));
            float set = settings.autoShutter ? now.nanos * 360f * settings.fps / 1e9f : settings.angle;
            String[] names = new String[Exposure.ANGLES.length];
            int nearest = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = Exposure.angle(Exposure.ANGLES[i]);
                if (Math.abs(Exposure.ANGLES[i] - set) < Math.abs(Exposure.ANGLES[nearest] - set)) nearest = i;
            }
            return ruler(Dial.SHUTTER, names, 1, nearest, i -> setAngle(Exposure.ANGLES[i]));
        }
        List<Long> speeds = Exposure.speeds(lens.exposure.getLower(), settings.video ? 1_000_000_000L / settings.fps : lens.exposure.getUpper());
        if (speeds.isEmpty()) return null;
        long set = settings.autoShutter ? now.nanos : settings.shutter();
        String[] names = new String[speeds.size()];
        int nearest = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = Exposure.speed(speeds.get(i));
            if (Math.abs(speeds.get(i) - set) < Math.abs(speeds.get(nearest) - set)) nearest = i;
        }
        return ruler(Dial.SHUTTER, names, 1, nearest, i -> {
            settings.autoShutter = false;
            if (settings.video) settings.angle = speeds.get(i) * 360f * settings.fps / 1e9f;
            else settings.nanos = speeds.get(i);
        });
    }

    private void setAngle(float angle) {
        settings.autoShutter = false;
        settings.angle = angle;
    }

    private View isoDial(LinearLayout chips) {
        if (lens.manual) {
            pick(chips, getString(R.string.camera_auto), settings.autoIso, () -> {
                settings.autoIso = true;
                settings.ev = 0;
            });
            pick(chips, getString(R.string.camera_manual), !settings.autoIso, () -> {
                if (settings.autoIso && now.iso > 0) settings.iso = now.iso;
                settings.autoIso = false;
            });
        }
        if (!settings.autoIso && lens.manual) {
            List<Integer> isos = Exposure.isos(lens.iso.getLower(), lens.iso.getUpper());
            String[] names = new String[isos.size()];
            int nearest = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = String.valueOf(isos.get(i));
                if (Math.abs(isos.get(i) - settings.iso) < Math.abs(isos.get(nearest) - settings.iso)) nearest = i;
            }
            return ruler(Dial.ISO, names, 1, nearest, i -> settings.iso = isos.get(i));
        }
        // Automatic: only how bright it should be.
        String[] names = new String[19];
        for (int i = 0; i < names.length; i++) {
            float ev = (i - 9) / 3f;
            names[i] = i == 9 ? "0 EV" : String.format(Locale.getDefault(), "%+.1f", ev);
        }
        return ruler(Dial.ISO, names, 1, Math.round(settings.ev * 3) + 9, i -> settings.ev = (i - 9) / 3f);
    }

    private View whiteDial(LinearLayout chips, Dial dial) {
        pick(chips, getString(R.string.camera_auto), settings.autoWhite, () -> settings.autoWhite = true);
        pick(chips, getString(R.string.camera_lock), !settings.autoWhite && lens.balance == null, this::keepWhite);
        if (lens.balance == null) return null;
        String[] lights = getResources().getStringArray(R.array.camera_whites);
        if (dial == Dial.WHITE) {
            for (int i = 0; i < WHITES.length; i++) {
                int kelvin = WHITES[i];
                pick(chips, lights[i], !settings.autoWhite && settings.kelvin == kelvin && settings.tint == 0, () -> {
                    settings.autoWhite = false;
                    settings.kelvin = kelvin;
                    settings.tint = 0;
                });
            }
            String[] names = new String[(WhiteBalance.MAX - WhiteBalance.MIN) / KELVIN_STEP + 1];
            for (int i = 0; i < names.length; i++) names[i] = WhiteBalance.MIN + i * KELVIN_STEP + "K";
            int set = settings.autoWhite && now.kelvin > 0 ? now.kelvin : settings.kelvin;
            return ruler(dial, names, 10, Math.round((set - WhiteBalance.MIN) / (float) KELVIN_STEP), i -> {
                keepWhite();
                settings.kelvin = WhiteBalance.MIN + i * KELVIN_STEP;
            });
        }
        String[] names = new String[2 * WhiteBalance.MAX_TINT + 1];
        for (int i = 0; i < names.length; i++) names[i] = String.valueOf(i - WhiteBalance.MAX_TINT);
        return ruler(dial, names, 10, (settings.autoWhite ? now.tint : settings.tint) + WhiteBalance.MAX_TINT, i -> {
            keepWhite();
            settings.tint = i - WhiteBalance.MAX_TINT;
        });
    }

    /** From automatic to what it chose. */
    private void keepWhite() {
        if (settings.autoWhite && now.kelvin > 0) {
            settings.kelvin = Math.max(WhiteBalance.MIN, Math.min(WhiteBalance.MAX, now.kelvin));
            settings.tint = now.tint;
        }
        settings.autoWhite = false;
    }

    private void closePanel() {
        removePanel();
        open = null;
        settingsOpen = false;
        settingsScroll = 0;
        show();
    }

    private void removePanel() {
        if (panel != null) hud.removeView(panel);
        panel = null;
    }

    // ---- All settings ----

    private void openSettings() {
        if (lens == null) return;
        removePanel();
        open = null;
        settingsOpen = true;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(16), ui.dp(4), 0, ui.dp(20));
        if (!lens.heights().isEmpty()) addFilmSettings(page);
        header(page, R.string.camera_photos);
        if (lens.raw) choice(page, R.string.camera_format, new String[] { "JPEG", "JPEG + DNG" }, settings.raw ? 1 : 0, i -> settings.raw = i == 1);
        addAidSettings(page);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        scroll.setBackground(shape(PANEL, 12));
        scroll.setClipToOutline(true);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> settingsScroll = y);
        int before = settingsScroll;
        scroll.post(() -> scroll.scrollTo(0, before));
        boolean wide = isWide();
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(wide ? ui.dp(440) : -1, -1, Gravity.END);
        at.setMargins(ui.dp(8), ui.dp(wide ? 8 : 84), ui.dp(wide ? 96 : 8), ui.dp(wide ? 8 : 136));
        panel = scroll;
        hud.addView(scroll, at);
        show();
    }

    private void addFilmSettings(LinearLayout page) {
        header(page, R.string.camera_films);
        List<Integer> heights = lens.heights();
        String[] sizes = new String[heights.size()];
        for (int i = 0; i < sizes.length; i++) sizes[i] = height(heights.get(i));
        choice(page, R.string.camera_resolution, sizes, heights.indexOf(settings.height), i -> {
            settings.height = heights.get(i);
            fitToLens();
        });
        List<Integer> rates = lens.rates(settings.height);
        String[] names = new String[rates.size()];
        for (int i = 0; i < names.length; i++) names[i] = String.valueOf(rates.get(i));
        choice(page, R.string.camera_rate, names, rates.indexOf(settings.fps), i -> settings.fps = rates.get(i));
        if (hevc) choice(page, R.string.camera_codec, new String[] { "HEVC", "H.264" }, settings.hevc ? 0 : 1, i -> settings.hevc = i == 0);
        String[] qualities = getResources().getStringArray(R.array.camera_qualities);
        for (int i = 0; i < qualities.length; i++) {
            qualities[i] += String.format(Locale.getDefault(), " · %d Mb/s",
                    Framing.bitrate(settings.height * 16 / 9, settings.height, settings.fps, settings.hevc, i) / 1_000_000);
        }
        choice(page, R.string.camera_quality, qualities, settings.quality, i -> settings.quality = i);
        String[] offOn = { getString(R.string.camera_off), getString(R.string.camera_on) };
        choice(page, R.string.camera_sound, offOn, settings.audio ? 1 : 0, i -> {
            settings.audio = i == 1;
            if (settings.audio && !has(Manifest.permission.RECORD_AUDIO)) requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, REQUEST_PERMISSIONS);
        });
        if (lens.canSteady || lens.canSteadyOptically) {
            String[] all = getResources().getStringArray(R.array.camera_steady);
            int[] modes = !lens.canSteady ? new int[] { 0, 2 } : lens.canSteadyOptically ? new int[] { 0, 1, 2 } : new int[] { 0, 1 };
            String[] shown = new String[modes.length];
            int selected = 0;
            for (int i = 0; i < modes.length; i++) {
                shown[i] = all[modes[i]];
                if (modes[i] == settings.steady || modes[i] == 2 && !lens.canSteady && settings.steady == 1) selected = i;
            }
            choice(page, R.string.camera_stabilization, shown, selected, i -> settings.steady = modes[i]);
        }
        choice(page, R.string.camera_shutter_as, getResources().getStringArray(R.array.camera_shutters), settings.showSpeed ? 1 : 0, i -> settings.showSpeed = i == 1);
    }

    private void addAidSettings(LinearLayout page) {
        header(page, R.string.camera_monitor);
        String[] zebras = new String[ZEBRAS.length];
        int zebra = 0;
        for (int i = 0; i < zebras.length; i++) {
            zebras[i] = ZEBRAS[i] + "%";
            if (ZEBRAS[i] == settings.zebraLevel) zebra = i;
        }
        choice(page, R.string.camera_zebra_from, zebras, zebra, i -> settings.zebraLevel = ZEBRAS[i]);
        choice(page, R.string.camera_peaking_color, getResources().getStringArray(R.array.camera_colors), settings.peakingColor, i -> settings.peakingColor = i);
        choice(page, R.string.camera_guide, GuidesView.GUIDES, settings.guide, i -> {
            settings.guide = i;
            settings.guides = true;
        });
        choice(page, R.string.camera_grid, getResources().getStringArray(R.array.camera_grids), settings.grid, i -> settings.grid = i);
        String[] areas = new String[SAFE_AREAS.length];
        int area = 0;
        for (int i = 0; i < areas.length; i++) {
            areas[i] = i == 0 ? getString(R.string.camera_off) : SAFE_AREAS[i] + "%";
            if (SAFE_AREAS[i] == settings.safeArea) area = i;
        }
        choice(page, R.string.camera_safe_area, areas, area, i -> settings.safeArea = SAFE_AREAS[i]);

        header(page, R.string.camera_lut);
        String[] looks = getResources().getStringArray(R.array.camera_luts);
        boolean own = lutFile().exists();
        String[] all = new String[looks.length + (own ? 2 : 1)];
        System.arraycopy(looks, 0, all, 0, looks.length);
        if (own) all[looks.length] = Settings.preferences(this).getString("lutName", "LUT");
        all[all.length - 1] = getString(R.string.camera_lut_import);
        choice(page, R.string.camera_look, all, settings.lutIndex < 0 ? looks.length : settings.lutIndex, i -> {
            if (i == all.length - 1) {
                importLut();
                return;
            }
            settings.lutIndex = i < looks.length ? i : -1;
            settings.lut = true;
            loadLut();
        });
        choice(page, R.string.camera_lut_save, new String[] { getString(R.string.camera_lut_show), getString(R.string.camera_lut_bake) },
                settings.bakeLut ? 1 : 0, i -> settings.bakeLut = i == 1);
    }

    private void header(LinearLayout page, int name) {
        TextView header = label(getString(name), 17, TEXT);
        header.setPadding(0, ui.dp(18), 0, ui.dp(2));
        page.addView(header);
    }

    /** A setting with a few values next to each other. */
    private void choice(LinearLayout page, int name, String[] values, int selected, IntConsumer action) {
        TextView title = label(getString(name), 12, MUTED);
        title.setPadding(0, ui.dp(10), 0, ui.dp(6));
        page.addView(title);
        LinearLayout chips = row();
        for (int i = 0; i < values.length; i++) {
            int which = i;
            addChip(chips, values[i], i == selected, () -> {
                action.accept(which);
                build(); // opens this page again, too
            });
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(chips);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, ui.dp(40)));
    }

    // ---- LUTs ----

    private File lutFile() {
        return new File(getFilesDir(), "camera.cube");
    }

    private void loadLut() {
        int index = settings.lutIndex;
        worker.execute(() -> {
            Lut loaded = null;
            try {
                loaded = index >= 0 ? Lut.builtIn(index) : readLut(lutFile());
            } catch (IOException e) {
                Log.w(CameraEngine.TAG, "LUT", e);
            }
            Lut result = loaded;
            main.post(() -> {
                if (index != settings.lutIndex) return;
                lut = result;
                finder.setLut(result);
                changed();
            });
        });
    }

    private static Lut readLut(File file) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            return Lut.read(reader);
        }
    }

    private void importLut() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_LUT);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.camera_error_lut, Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_LUT || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri from = data.getData();
        worker.execute(() -> {
            File copy = new File(getCacheDir(), "camera.cube");
            boolean ok = false;
            try (InputStream in = getContentResolver().openInputStream(from); OutputStream out = new FileOutputStream(copy)) {
                byte[] buffer = new byte[65536];
                int size = 0;
                for (int count; in != null && (count = in.read(buffer)) > 0; ) {
                    size += count;
                    if (size > LARGEST_LUT) throw new IOException("Too large");
                    out.write(buffer, 0, count);
                }
                out.flush();
                readLut(copy);
                ok = copy.renameTo(lutFile());
            } catch (IOException | RuntimeException e) {
                Log.w(CameraEngine.TAG, "Import", e);
            }
            copy.delete();
            boolean imported = ok;
            String name = name(from);
            main.post(() -> {
                if (!imported) {
                    Toast.makeText(this, R.string.camera_error_lut, Toast.LENGTH_LONG).show();
                    return;
                }
                SharedPreferences.Editor edit = Settings.preferences(this).edit();
                edit.putString("lutName", name).apply();
                settings.lutIndex = -1;
                settings.lut = true;
                loadLut();
                build();
            });
        });
    }

    private String name(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri, new String[] { android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) return cursor.getString(0).replaceAll("(?i)\\.cube$", "");
        } catch (RuntimeException e) {
            Log.w(CameraEngine.TAG, "Name", e);
        }
        return "LUT";
    }

    // ---- Pieces ----

    /** Tells why there is no picture; 0 for nothing. */
    private void showMessage(int text) {
        if (message != null) hud.removeView(message);
        message = null;
        if (text == 0) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        TextView words = label(getString(text), 15, TEXT);
        words.setGravity(Gravity.CENTER);
        words.setLineSpacing(0, 1.3f);
        words.setPadding(ui.dp(40), 0, ui.dp(40), ui.dp(16));
        box.addView(words);
        if (text == R.string.camera_permission) box.addView(chip(getString(R.string.camera_allow), true, () -> {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                requestPermissions(new String[] { Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO }, REQUEST_PERMISSIONS);
            } else { // Android doesn't ask any more
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            }
        }), new LinearLayout.LayoutParams(-2, ui.dp(40)));
        message = box;
        hud.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    }

    private void showThumbnail() {
        thumbnail.setImageBitmap(lastPicture);
        thumbnail.setBackground(shape(lastShot == null ? 0 : RAISED, 10));
        thumbnail.setVisibility(lastShot == null ? View.INVISIBLE : View.VISIBLE);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private View space() {
        return new View(this);
    }

    private TextView label(CharSequence text, float size, int color) {
        return ui.label(text, size, color, false);
    }

    private Typeface typeface() {
        return label("", 12, TEXT).getTypeface();
    }

    private GradientDrawable shape(int color, float corner) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(ui.dp(corner));
        return shape;
    }

    private RippleDrawable touch(int color, float corner) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(color, corner), shape(0xFFFFFFFF, corner));
    }

    private void mark(TextView chip, boolean on) {
        chip.setTextColor(on ? 0xFF000000 : TEXT);
        chip.setBackground(touch(on ? ACCENT : RAISED, 8));
        chip.setSelected(on);
    }

    private TextView chip(String text, boolean selected, Runnable action) {
        TextView chip = label(text, 13, TEXT);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        chip.setMinHeight(ui.dp(36));
        mark(chip, selected);
        chip.setOnClickListener(view -> action.run());
        return chip;
    }

    private void addChip(LinearLayout to, String text, boolean selected, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, ui.dp(36));
        params.setMargins(ui.dp(2), ui.dp(2), ui.dp(4), ui.dp(2));
        to.addView(chip(text, selected, action), params);
    }

    private ImageView iconButton(int icon, int description, Runnable action) {
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setColorFilter(TEXT);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(getString(description));
        button.setBackground(touch(0, 24));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /** White for photos, red for films, and a red square while one is running. */
    private final class ShutterButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ShutterButton(Context context) {
            super(context);
            setContentDescription(getString(!settings.video ? R.string.camera_take : since == 0 ? R.string.camera_record : R.string.camera_stop));
            setClickable(true);
            setFocusable(true);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float middle = getWidth() / 2f;
            float unit = getWidth() / 72f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4 * unit);
            paint.setColor(TEXT);
            canvas.drawCircle(middle, middle, 32 * unit, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(settings.video ? RED : TEXT);
            float size = (isPressed() ? 23 : 26) * unit;
            if (since != 0) canvas.drawRoundRect(middle - 13 * unit, middle - 13 * unit, middle + 13 * unit, middle + 13 * unit, 5 * unit, 5 * unit, paint);
            else canvas.drawCircle(middle, middle, size, paint);
        }
    }
}
