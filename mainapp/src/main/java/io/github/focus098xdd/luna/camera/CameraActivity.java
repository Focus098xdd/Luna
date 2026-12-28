package io.github.focus098xdd.luna.camera;

import android.Manifest;
import android.annotation.SuppressLint;
import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.Size;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.SettingsActivity;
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
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/**
 * LunaCamera: photos and films with the controls of a film camera. It is laid out for a phone held upright and turns with
 * it: on its side, what was at the top is on the left, and the values and the zoom are read from the side. Touching a value
 * opens a ruler for it. The volume buttons zoom, and LunaKeyService makes the power button the shutter.
 * {@link CameraEngine} runs the camera, {@link Viewfinder} shows it.
 */
public final class CameraActivity extends Activity implements CameraEngine.Listener, Viewfinder.Listener {
    /** Sent by LunaKeyService for the power button; only while this is in front does anyone listen. */
    public static final String ACTION_SHUTTER = "io.github.focus098xdd.luna.camera.SHUTTER";
    /** Tells LunaKeyService, which runs in another process, whether this is in front ({@link #EXTRA_FRONT}). */
    public static final String ACTION_FRONT = "io.github.focus098xdd.luna.camera.FRONT";
    public static final String EXTRA_FRONT = "front";
    /** What is on, or set by hand. */
    static final int ACCENT = 0xFFFFD60A;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xBFFFFFFF;
    private static final int RED = 0xFFFF3B30;
    private static final int GREEN = 0xFF30D158;
    /** On glass: something that can be touched, and what is chosen; dark, so that yellow can be read on it. */
    private static final int FILL = 0x1FFFFFFF;
    private static final int CHOSEN = 0x73000000;
    /** How dark glass is behind a control, behind a panel, and behind a page with much to read. */
    private static final float GLASS = 0.7f;
    private static final float PANEL = 0.86f;
    private static final float PAGE = 0.94f;
    private static final int REQUEST_PERMISSIONS = 1;
    private static final int REQUEST_LUT = 2;
    private static final int LARGEST_LUT = 20 << 20;
    private static final int[] WHITES = { 3200, 4000, 5600, 6500, 7500 };
    private static final int KELVIN_STEP = 50;
    private static final int[] ZEBRAS = { 70, 75, 80, 85, 90, 95, 100 };
    private static final int[] SAFE_AREAS = { 0, 80, 90, 95 };
    // How much the bars take of the screen, in dp:
    private static final int FIRST_BAR = 56;
    private static final int STRIP = 52;
    private static final int BUTTONS = 84;
    private static final int ZOOM = 44;
    private static final int LAST_BARS = STRIP + BUTTONS + ZOOM;
    private static final int ZOOM_STEPS = 1000;
    /** How much closer one press of a volume button goes, and every second it is held. */
    private static final double ZOOM_PRESS = 1.1;
    private static final double ZOOM_HELD = 2.5;
    private static final long STATUS_EVERY = 10_000;

    /** What a panel opens for: the values in the strip, and the aids. */
    private enum Dial {
        LIGHT(R.string.camera_light), FPS(R.string.camera_rate), WHITE(R.string.camera_white), ISO(R.string.camera_iso),
        SHUTTER(R.string.camera_shutter), FOCUS(R.string.camera_focus), AIDS(R.string.camera_aids);

        final int name;

        Dial(int name) {
            this.name = name;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AudioMeter audio = new AudioMeter();
    private final Map<Dial, TextView> dials = new EnumMap<>(Dial.class);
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
    /** What a swipe hides. */
    private final List<View> bars = new ArrayList<>();
    /** What stands on frosted glass: the corners' radius and how far the glass is smaller, in dp, and how dark it is. */
    private final Map<View, float[]> glass = new LinkedHashMap<>();
    private float[] laid = new float[0];
    /** Covers the part of the picture that is free of bars. */
    private FrameLayout onPicture;
    /** The histogram and the lenses, where a ruler opens. */
    private View foot;
    private TextView format;
    private TextView zoomed;
    private TextView timecode;
    private MetersView meters;
    private final List<TextView> stops = new ArrayList<>();
    private TextView lock;
    private ImageView grid;
    private ImageView aids;
    private TextView mode;
    private SeekBar zoomBar;
    private TextView space;
    private TextView battery;
    private ImageView thumbnail;
    private ShutterButton shutter;
    private boolean wasFilming;
    private View message;
    private View notice;
    private View panel;
    /** The value whose ruler is open, or null. */
    private Dial open;
    private boolean settingsOpen;
    private int settingsScroll;

    /** 1 while the zoom goes in with a volume button, -1 out. */
    private int zooming;
    private long zoomedAt;
    private final Runnable zoomOn = new Runnable() {
        @Override public void run() {
            long time = SystemClock.uptimeMillis();
            zoomTo((float) (settings.zoom * Math.pow(ZOOM_HELD, zooming * (time - zoomedAt) / 1000.0)));
            zoomedAt = time;
            main.postDelayed(this, 30);
        }
    };
    private final Runnable status = new Runnable() {
        @Override public void run() {
            showStatus();
            tellKeys(true); // again and again: the service may have started after this
            main.postDelayed(this, STATUS_EVERY);
        }
    };
    private final BroadcastReceiver shutterKey = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            press();
        }
    };
    private boolean feeling;
    private final SensorEventListener gravity = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            guides.setRoll(Framing.roll(event.values[0], event.values[1], display() * 90));
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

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
        root.getViewTreeObserver().addOnPreDrawListener(this::layGlass);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets edge = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            hud.setPadding(edge.left, edge.top, edge.right, edge.bottom);
            takeEdges();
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
        if (!lens.hasShape(settings.shape)) settings.shape = 0;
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
        ContextCompat.registerReceiver(this, shutterKey, new IntentFilter(ACTION_SHUTTER), ContextCompat.RECEIVER_NOT_EXPORTED);
        status.run();
        changed();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        tellKeys(false);
        unregisterReceiver(shutterKey);
        main.removeCallbacks(status);
        main.removeCallbacks(zoomOn);
        feelGravity(false);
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
        feelGravity(resumed && settings.level);
        showMessage(lens == null ? R.string.camera_none : allowed ? 0 : R.string.camera_permission);
        show();
    }

    private void tellKeys(boolean front) {
        sendBroadcast(new Intent(ACTION_FRONT).setPackage(getPackageName()).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(EXTRA_FRONT, front));
    }

    private void feelGravity(boolean on) {
        if (on == feeling) return;
        feeling = on;
        SensorManager sensors = getSystemService(SensorManager.class);
        Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (sensor == null) sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (!on) sensors.unregisterListener(gravity);
        else if (sensor != null) sensors.registerListener(gravity, sensor, SensorManager.SENSOR_DELAY_GAME);
    }

    private void zoomTo(float zoom) {
        if (lens == null) return;
        if (Math.abs(zoom - 1) < 0.005f) zoom = 1;
        zoom = Math.max(lens.minZoom, Math.min(lens.maxZoom, zoom));
        if (zoom == settings.zoom) return;
        settings.zoom = zoom;
        changed();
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
        int zoom = code == KeyEvent.KEYCODE_VOLUME_UP ? 1 : code == KeyEvent.KEYCODE_VOLUME_DOWN ? -1 : 0;
        if (zoom == 0 && code != KeyEvent.KEYCODE_CAMERA) return super.onKeyDown(code, event);
        if (event.getRepeatCount() > 0) return true;
        if (zoom == 0) {
            press();
            return true;
        }
        zooming = zoom;
        zoomTo((float) (settings.zoom * Math.pow(ZOOM_PRESS, zoom)));
        main.removeCallbacks(zoomOn);
        zoomedAt = SystemClock.uptimeMillis() + 300;
        main.postDelayed(zoomOn, 300);
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) {
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return super.onKeyUp(code, event);
        main.removeCallbacks(zoomOn);
        return true; // or the volume's own panel comes
    }

    // ---- What the camera tells ----

    @Override public void onTexture(SurfaceTexture texture) {
        this.texture = texture;
        changed();
    }

    @Override public void onPlaced() {
        guides.invalidate();
        place();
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
        if (resumed) say(message);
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
            say(R.string.camera_no_gallery);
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
                zoomTo(settings.zoom * detector.getScaleFactor());
                return true;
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
        if (lock) say(R.string.camera_locked);
    }

    // ---- The display ----

    private boolean isWide() {
        Configuration config = getResources().getConfiguration();
        return config.screenWidthDp > config.screenHeightDp;
    }

    /** Tells the viewfinder what the bars take. */
    private void takeEdges() {
        int first = ui.dp(FIRST_BAR);
        int last = ui.dp(LAST_BARS);
        boolean wide = isWide();
        finder.setTaken(hud.getPaddingLeft() + (wide ? first : 0), hud.getPaddingTop() + (wide ? 0 : first),
                hud.getPaddingRight() + (wide ? last : 0), hud.getPaddingBottom() + (wide ? 0 : last));
    }

    /** Lays what stands on the picture over the part that can be seen. */
    private void place() {
        if (onPicture == null || finder.getWidth() == 0) return;
        RectF at = finder.picture();
        boolean wide = isWide();
        int first = ui.dp(FIRST_BAR);
        int last = ui.dp(LAST_BARS);
        int left = Math.max(Math.round(at.left) - hud.getPaddingLeft(), wide ? first : 0);
        int top = Math.max(Math.round(at.top) - hud.getPaddingTop(), wide ? 0 : first);
        int right = Math.max(Math.round(finder.getWidth() - at.right) - hud.getPaddingRight(), wide ? last : 0);
        int bottom = Math.max(Math.round(finder.getHeight() - at.bottom) - hud.getPaddingBottom(), wide ? 0 : last);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) onPicture.getLayoutParams();
        if (params.leftMargin == left && params.topMargin == top && params.rightMargin == right && params.bottomMargin == bottom) return;
        params.setMargins(left, top, right, bottom);
        onPicture.setLayoutParams(params);
    }

    /** Lays everything out anew, for how the device is held and what it does. */
    private void build() {
        boolean wide = isWide();
        hud.removeAllViews();
        glass.keySet().removeIf(each -> each != notice);
        bars.clear();
        dials.clear();
        stops.clear();
        panel = null;
        message = null;
        boolean still = since == 0; // changing the camera or its format would end the film

        // On the picture
        onPicture = new FrameLayout(this);
        onPicture.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        format = fact();
        zoomed = fact();
        LinearLayout facts = row();
        facts.addView(format);
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
        beside.leftMargin = ui.dp(6);
        facts.addView(zoomed, beside);
        onPicture.addView(facts, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        timecode = fact();
        timecode.setVisibility(settings.video ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams clock = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | (wide ? Gravity.END : Gravity.CENTER_HORIZONTAL));
        clock.topMargin = wide ? 0 : ui.dp(38);
        onPicture.addView(timecode, clock);
        meters = new MetersView(this, audio);
        meters.setContentDescription(getString(R.string.camera_meters));
        glass(meters, 14, 0, GLASS);
        FrameLayout left = new FrameLayout(this);
        left.addView(meters, new FrameLayout.LayoutParams(-2, ui.dp(44)));
        LinearLayout below = row();
        below.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        addStops(below);
        foot = below;
        onPicture.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        addBar(onPicture, new FrameLayout.LayoutParams(-1, -1));

        // Before the picture
        thumbnail = new ImageView(this);
        thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbnail.setContentDescription(getString(R.string.camera_last));
        thumbnail.setOnClickListener(view -> openLast());
        thumbnail.setClipToOutline(true);
        thumbnail.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                int in = ui.dp(2);
                outline.setOval(in, in, view.getWidth() - in, view.getHeight() - in);
            }
        });
        givesWay(thumbnail);
        lock = letters("AE", R.string.camera_lock_exposure, 15, () -> {
            settings.lockExposure = !settings.lockExposure;
            changed();
        });
        View shape = letters(lens == null ? "" : settings.video ? height(settings.height) : Lens.SHAPE_NAMES[settings.shape],
                settings.video ? R.string.camera_resolution : R.string.camera_shape, 13, this::nextShape);
        View gear = iconButton(R.drawable.ic_menu_settings, R.string.camera_settings, () -> {
            if (settingsOpen) closePanel();
            else openSettings();
        });
        for (View each : new View[] { shape, gear }) each.setVisibility(still ? View.VISIBLE : View.INVISIBLE);
        grid = iconButton(R.drawable.ic_camera_grid, R.string.camera_grid, () -> {
            settings.grid = (settings.grid + 1) % getResources().getStringArray(R.array.camera_grids).length;
            changed();
        });
        LinearLayout first = bar(wide, thumbnail, grid, shape, lock, gear);
        addBar(first, wide ? new FrameLayout.LayoutParams(ui.dp(FIRST_BAR), -1, Gravity.START) : new FrameLayout.LayoutParams(-1, ui.dp(FIRST_BAR), Gravity.TOP));

        // After it: the values, the buttons and the zoom
        LinearLayout strip = row();
        for (Dial each : Dial.values()) {
            if (each != Dial.AIDS && (each != Dial.FPS || settings.video)) strip.addView(dial(each), new LinearLayout.LayoutParams(0, -1, 1));
        }
        aids = iconButton(R.drawable.ic_camera_aids, R.string.camera_aids, () -> toggle(Dial.AIDS));
        View flip = iconButton(R.drawable.ic_camera_flip, R.string.camera_flip, () -> selectLens(otherSide()));
        flip.setVisibility(still && otherSide() != null ? View.VISIBLE : View.INVISIBLE);
        shutter = new ShutterButton(this, settings.video, wasFilming, !still,
                !settings.video ? R.string.camera_take : still ? R.string.camera_record : R.string.camera_stop);
        shutter.setOnClickListener(view -> press());
        wasFilming = !still;
        View other;
        if (still) {
            other = iconButton(settings.video ? R.drawable.ic_camera_photo : R.drawable.ic_camera_video,
                    settings.video ? R.string.camera_to_photos : R.string.camera_to_video, () -> setVideo(!settings.video));
        } else {
            other = new ShutterButton(this, false, false, false, R.string.camera_take);
            other.setOnClickListener(view -> engine.takePhoto(turn()));
        }
        other.setVisibility(lens != null && !lens.heights().isEmpty() ? View.VISIBLE : View.INVISIBLE);
        mode = letters("", R.string.camera_mode, 18, this::switchMode);
        LinearLayout buttons = bar(wide, aids, flip, shutter, other, mode);
        LinearLayout zoom = zoomRow();
        LinearLayout last = new LinearLayout(this);
        last.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        last.setClickable(true); // the picture behind it isn't touched
        View values = wide ? new Turned(this, strip) : strip;
        View slider = wide ? new Turned(this, zoom) : zoom;
        glass(values, 23, 0, GLASS);
        glass(slider, 19, 0, GLASS);
        last.addView(values, size(wide, STRIP, 3));
        if (!wide) last.addView(slider, size(false, ZOOM, 3));
        last.addView(buttons, size(wide, BUTTONS, 0));
        if (wide) last.addView(slider, size(true, ZOOM, 3)); // upright, a finger there would wake the gesture for going home
        bars.add(values);
        bars.add(slider);
        hud.addView(last, wide ? new FrameLayout.LayoutParams(-2, -1, Gravity.END) : new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        for (View each : bars) each.setVisibility(hidden ? View.GONE : View.VISIBLE);
        takeEdges();
        place();
        showThumbnail();
        showStatus();
        changed();
        if (settingsOpen) openSettings();
        else if (open != null) openDial(open);
    }

    /** @param gap leaves this much free on both sides, and more at the ends */
    private LinearLayout.LayoutParams size(boolean wide, int thickness, int gap) {
        int inner = ui.dp(thickness - 2 * gap);
        LinearLayout.LayoutParams size = wide ? new LinearLayout.LayoutParams(inner, -1) : new LinearLayout.LayoutParams(-1, inner);
        int side = ui.dp(gap);
        int end = side == 0 ? 0 : ui.dp(10);
        size.setMargins(wide ? side : end, wide ? end : side, wide ? side : end, wide ? end : side);
        return size;
    }

    private void addBar(View bar, FrameLayout.LayoutParams at) {
        bars.add(bar);
        hud.addView(bar, at);
    }

    /** Controls along an edge, from left to right on an upright screen and from bottom to top on one that lies on its side. */
    private LinearLayout bar(boolean wide, View... controls) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setClickable(true); // the picture behind it isn't touched
        int end = ui.dp(12);
        bar.setPadding(wide ? 0 : end, wide ? end : 0, wide ? 0 : end, wide ? end : 0);
        for (int i = 0; i < controls.length; i++) {
            if (i > 0) bar.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
            View control = controls[wide ? controls.length - 1 - i : i];
            int side = control == shutter ? 76 : 48;
            bar.addView(control, new LinearLayout.LayoutParams(ui.dp(side), ui.dp(side)));
            if (control != thumbnail) glass(control, side / 2f, control == shutter ? 3 : 2, GLASS);
        }
        return bar;
    }

    private LinearLayout zoomRow() {
        LinearLayout row = row();
        row.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        space = label("", 12, MUTED);
        battery = ui.label("", 10, 0xFF000000, true);
        battery.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        battery.setGravity(Gravity.CENTER);
        battery.setPadding(0, 0, ui.dp(3), 0);
        zoomBar = new SeekBar(this);
        zoomBar.setMax(ZOOM_STEPS);
        zoomBar.setContentDescription(getString(R.string.camera_zoom));
        LayerDrawable track = new LayerDrawable(new android.graphics.drawable.Drawable[] { shape(0x40FFFFFF, 2),
                new ClipDrawable(shape(TEXT, 2), Gravity.START, ClipDrawable.HORIZONTAL) });
        track.setId(0, android.R.id.background);
        track.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) {
            track.setLayerHeight(i, ui.dp(4));
            track.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL);
        }
        zoomBar.setProgressDrawable(track);
        GradientDrawable knob = shape(TEXT, 9);
        knob.setSize(ui.dp(28), ui.dp(18));
        zoomBar.setThumb(knob);
        zoomBar.setSplitTrack(false);
        zoomBar.setEnabled(lens != null && lens.maxZoom > lens.minZoom);
        zoomBar.setAlpha(zoomBar.isEnabled() ? 1 : 0.4f);
        zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                if (byUser) zoomTo((float) (lens.minZoom * Math.pow(lens.maxZoom / lens.minZoom, progress / (double) ZOOM_STEPS)));
            }

            @Override public void onStartTrackingTouch(SeekBar bar) { }

            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        row.addView(space);
        row.addView(sign("−", 1), new LinearLayout.LayoutParams(ui.dp(36), -1));
        row.addView(zoomBar, new LinearLayout.LayoutParams(0, -1, 1));
        row.addView(sign("+", 0), new LinearLayout.LayoutParams(ui.dp(36), -1));
        row.addView(battery, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(14)));
        return row;
    }

    /** An end of the zoom, which goes there when it is touched. */
    private View sign(String text, int end) {
        TextView sign = label(text, 18, TEXT);
        givesWay(sign);
        sign.setGravity(Gravity.CENTER);
        sign.setContentDescription(getString(end == 1 ? R.string.camera_zoom_out : R.string.camera_zoom_in));
        sign.setOnClickListener(view -> zoomTo((float) (settings.zoom * (end == 1 ? 1 / ZOOM_PRESS : ZOOM_PRESS))));
        return sign;
    }

    /** The lenses of this side, or if there is only one, steps of its zoom. */
    private void addStops(LinearLayout row) {
        if (lens == null) return;
        LinearLayout to = row();
        int edge = ui.dp(3);
        to.setPadding(edge, edge, edge, edge);
        List<Lens> side = new ArrayList<>();
        for (Lens each : lenses) if (each.front == lens.front && (since == 0 || each == lens)) side.add(each);
        side.sort((a, b) -> Integer.compare(a.millimeters, b.millimeters));
        if (side.size() > 1) {
            for (Lens each : side) addStop(to, each.millimeters, 1, () -> selectLens(each)).setTag(each);
        }
        List<Float> zooms = new ArrayList<>(List.of(1f, 2f, 5f));
        if (lens.minZoom < 1) zooms.add(0, lens.minZoom);
        zooms.removeIf(each -> each > lens.maxZoom);
        if (side.size() == 1 && zooms.size() > 1) for (float each : zooms) addStop(to, lens.millimeters, each, () -> zoomTo(each)).setTag(each);
        if (stops.isEmpty()) return;
        glass(to, 22, 0, GLASS);
        row.addView(to);
    }

    private View addStop(LinearLayout to, int millimeters, float zoom, Runnable action) {
        TextView stop = ui.label("", 13, TEXT, true);
        stop.setFontFeatureSettings("tnum");
        stop.setGravity(Gravity.CENTER);
        stop.setContentDescription(millimeters == 0 ? zoom(zoom) + "×" : getString(R.string.camera_millimeters, Math.round(millimeters * zoom)));
        stop.setOnClickListener(view -> action.run());
        givesWay(stop);
        to.addView(stop, new LinearLayout.LayoutParams(ui.dp(42), ui.dp(38)));
        stops.add(stop);
        return stop;
    }

    private void selectLens(Lens next) {
        if (next == lens) zoomTo(1);
        if (next == null || next == lens) return;
        lens = next;
        settings.zoom = 1;
        settings.autoFocus = true;
        fitToLens();
        now = new CameraEngine.Readings();
        if (settingsOpen || open != null) closePanel();
        build(); // it may have other tools
    }

    /** The first lens on the device's other side, or null. */
    private Lens otherSide() {
        for (Lens each : lenses) if (each.front != lens.front) return each;
        return null;
    }

    private void nextShape() {
        if (lens == null) return;
        if (settings.video) {
            List<Integer> heights = lens.heights();
            settings.height = heights.get((heights.indexOf(settings.height) + 1) % heights.size());
            fitToLens();
        } else {
            do settings.shape = (settings.shape + 1) % Lens.SHAPES.length;
            while (settings.shape != 0 && !lens.hasShape(settings.shape));
        }
        build();
    }

    /** From automatic to what it chose, to go on from there by hand, and back. */
    private void switchMode() {
        if (lens == null || !lens.manual) {
            say(R.string.camera_only_auto);
            return;
        }
        boolean manual = settings.autoShutter && settings.autoIso;
        if (manual) keepExposure();
        settings.autoShutter = settings.autoIso = !manual;
        if (open != null) closePanel();
        changed();
    }

    private void keepExposure() {
        if (now.iso > 0) settings.iso = now.iso;
        if (now.nanos > 0 && settings.video) settings.angle = Math.min(360, now.nanos * 360f * settings.fps / 1e9f);
        else if (now.nanos > 0) settings.nanos = now.nanos;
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
        TextView view = label("", 15, TEXT);
        view.setFontFeatureSettings("tnum");
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(2);
        view.setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        view.setPadding(ui.dp(2), 0, ui.dp(2), 0);
        view.setOnClickListener(tapped -> toggle(dial));
        givesWay(view);
        dials.put(dial, view);
        return view;
    }

    private void toggle(Dial dial) {
        if (dial == Dial.LIGHT) {
            if (lens == null || !lens.flash) return;
            settings.flash = settings.video ? (settings.flash == 0 ? 1 : 0) : (settings.flash + 2) % 3;
            changed();
        } else if (open == dial) {
            closePanel();
        } else {
            openDial(dial);
        }
    }

    /** Writes what is set, or what the camera chose. */
    private void show() {
        dials.forEach(this::write);
        if (settings.video) {
            set(format, height(settings.height) + "  " + (settings.hevc ? "HEVC" : "H.264"));
        } else {
            Size size = lens == null ? new Size(0, 0) : lens.photo(settings.shape);
            set(format, String.format(Locale.getDefault(), "%.1f MP  %s", size.getWidth() * size.getHeight() / 1e6,
                    settings.raw && lens != null && lens.raw ? "JPEG+DNG" : "JPEG"));
        }
        if (since != 0 && now.dropped > 0) set(format, getResources().getQuantityString(R.plurals.camera_dropped, now.dropped, now.dropped));
        warn(format, since != 0 && now.dropped > 0);
        if (lens != null) {
            float factor = factor(lens) * settings.zoom;
            TextView near = null;
            for (TextView each : stops) {
                if (each.getTag() == lens || each.getTag() instanceof Float && (near == null || (Float) each.getTag() < settings.zoom + 0.01f)) near = each;
            }
            for (TextView each : stops) {
                boolean on = each == near;
                set(each, on ? zoom(factor) + "×" : zoom(each.getTag() instanceof Lens ? factor((Lens) each.getTag()) : factor(lens) * (Float) each.getTag()));
                if (each.isSelected() == on) continue;
                each.setSelected(on);
                each.setTextColor(on ? ACCENT : TEXT);
                each.setBackground(on ? shape(CHOSEN, 19) : null);
            }
            int millimeters = Math.round(lens.millimeters * settings.zoom);
            List<String> about = new ArrayList<>();
            if (stops.isEmpty()) about.add(zoom(factor) + "×");
            if (millimeters > 0) about.add(millimeters + " mm");
            if (now.aperture > 0) about.add(String.format(Locale.getDefault(), "ƒ%.1f", now.aperture));
            set(zoomed, String.join("  ", about));
            zoomed.setVisibility(about.isEmpty() ? View.GONE : View.VISIBLE);
            if (!zoomBar.isPressed() && lens.maxZoom > lens.minZoom) {
                zoomBar.setProgress((int) Math.round(ZOOM_STEPS * Math.log(settings.zoom / lens.minZoom) / Math.log(lens.maxZoom / lens.minZoom)));
            }
        }
        lock.setTextColor(settings.lockExposure ? ACCENT : TEXT);
        lock.setSelected(settings.lockExposure);
        if (!Integer.valueOf(settings.grid).equals(grid.getTag())) {
            grid.setTag(settings.grid);
            grid.setImageResource(settings.grid == 2 ? R.drawable.ic_camera_crosshair : R.drawable.ic_camera_grid);
            grid.setColorFilter(settings.grid == 0 ? TEXT : ACCENT);
            grid.setContentDescription(getString(R.string.camera_grid) + ", " + getResources().getStringArray(R.array.camera_grids)[settings.grid]);
        }
        aids.setColorFilter(settings.zebra || settings.peaking || settings.falseColor || settings.guides || settings.lut ? ACCENT : TEXT);
        set(mode, settings.autoShutter ? settings.autoIso ? "A" : "I" : settings.autoIso ? "S" : "M");
        mode.setTextColor(settings.autoShutter && settings.autoIso ? TEXT : ACCENT);
        showTime();
    }

    /** One value in the strip, under what it is; yellow if it was set by hand. */
    private void write(Dial dial, TextView view) {
        boolean automatic = dial == Dial.SHUTTER ? settings.autoShutter : dial == Dial.ISO ? settings.autoIso
                : dial == Dial.WHITE ? settings.autoWhite : dial != Dial.FOCUS || settings.autoFocus;
        String value = value(dial);
        if (value.isEmpty()) value = "–";
        else if (dial == Dial.WHITE && Character.isDigit(value.charAt(0))) value += "K";
        String name = dial == Dial.FPS ? "FPS" : dial == Dial.WHITE ? "WB" : dial == Dial.FOCUS ? automatic ? "AF" : "MF" : getString(dial.name);
        boolean chosen = open == dial;
        if (view.isSelected() != chosen) {
            view.setSelected(chosen);
            view.setBackground(chosen ? shape(CHOSEN, 20) : null);
        }
        boolean marked = !automatic || dial == Dial.LIGHT && settings.flash == 1;
        String all = name + "\n" + value;
        if (view.isActivated() == marked && all.contentEquals(view.getText())) return;
        view.setActivated(marked);
        SpannableString text = new SpannableString(all);
        int from = name.length() + 1;
        text.setSpan(new RelativeSizeSpan(0.68f), 0, from, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(MUTED), 0, from, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new StyleSpan(Typeface.BOLD), from, all.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(marked ? ACCENT : TEXT), from, all.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
        view.setContentDescription(getString(dial.name) + " " + value + (dial == Dial.LIGHT || dial == Dial.FPS ? ""
                : ", " + getString(automatic ? R.string.camera_auto : R.string.camera_manual)));
    }

    /** What changes slowly: the battery and the room for more. */
    private void showStatus() {
        BatteryManager power = getSystemService(BatteryManager.class);
        int percent = power.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        set(battery, String.valueOf(percent));
        battery.setContentDescription(getString(power.isCharging() ? R.string.camera_charging : R.string.camera_battery, percent));
        int color = power.isCharging() ? GREEN : percent <= 20 ? RED : TEXT;
        LayerDrawable cell = new LayerDrawable(new android.graphics.drawable.Drawable[] { shape(color, 4.5f), shape(color, 1) });
        cell.setLayerInset(0, 0, 0, ui.dp(3), 0);
        cell.setLayerInset(1, ui.dp(26), ui.dp(5), 0, ui.dp(5));
        battery.setBackground(cell);
        long free = Environment.getExternalStorageDirectory().getUsableSpace();
        int rate = Framing.bitrate(settings.height * 16 / 9, settings.height, settings.fps, settings.hevc, settings.quality);
        set(space, settings.video ? getString(R.string.camera_minutes, free * 8 / rate / 60) : String.format(Locale.getDefault(), "%.1f GB", free / 1e9));
    }

    private void showTime() {
        set(timecode, Framing.timecode(since == 0 ? 0 : (SystemClock.elapsedRealtime() - since) * 1_000_000, settings.fps));
        warn(timecode, since != 0);
    }

    private void warn(TextView fact, boolean on) {
        if (fact.isActivated() == on) return;
        fact.setActivated(on);
        fact.setBackground(on ? shape(RED, 14) : null);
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
            case LIGHT: return !lens.flash ? "–" : getString(new int[] { R.string.camera_off, R.string.camera_on, R.string.camera_auto }[settings.flash]);
            case FPS: return String.valueOf(settings.fps);
            case SHUTTER:
                long nanos = settings.autoShutter ? now.nanos : settings.shutter();
                if (nanos == 0) return "–";
                return settings.video && !settings.showSpeed ? Exposure.angle(Math.min(360, nanos * 360.0 * settings.fps / 1e9)) : Exposure.speed(nanos);
            case ISO:
                int iso = settings.autoIso ? now.iso : lens.iso == null ? settings.iso : lens.iso.clamp(settings.iso);
                return iso == 0 ? "–" : iso + (settings.ev == 0 || !settings.autoIso ? "" : settings.ev > 0 ? "+" : "−");
            case WHITE:
                int kelvin = settings.autoWhite || lens.balance == null ? now.kelvin : settings.kelvin;
                return kelvin == 0 ? getString(settings.autoWhite ? R.string.camera_auto : R.string.camera_lock) : String.valueOf(kelvin);
            default:
                float focus = settings.autoFocus ? now.focus : settings.focus;
                return focus < 0 ? "" : String.valueOf(Math.round(focus * 100));
        }
    }

    /** How much closer than this side's main camera, which is the first. */
    private float factor(Lens of) {
        for (Lens each : lenses) if (each.front == of.front && each.millimeters > 0) return of.millimeters == 0 ? 1 : of.millimeters / (float) each.millimeters;
        return 1;
    }

    /** As short as it can be: .5, 1, 1.2, 10. */
    private static String zoom(float zoom) {
        String text = String.format(Locale.getDefault(), zoom < 9.95f && Math.abs(zoom - Math.round(zoom)) >= 0.05f ? "%.1f" : "%.0f", zoom);
        return zoom < 0.95f ? text.substring(1) : text;
    }

    private boolean hasRuler(Dial dial) {
        return dial != Dial.FPS || settings.video;
    }

    /** Opens the ruler for one value. */
    private void openDial(Dial dial) {
        if (lens == null) return;
        boolean known = open == dial;
        removePanel();
        open = dial;
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        glass(sheet, 28, 0, PANEL);
        sheet.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        sheet.setClickable(true); // the picture behind it isn't touched
        LinearLayout chips = row();
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(chips);
        View ruler = null;
        int note = 0;
        switch (dial) {
            case AIDS:
                pick(chips, getString(R.string.camera_zebra), settings.zebra, () -> settings.zebra = !settings.zebra);
                pick(chips, getString(R.string.camera_peaking), settings.peaking, () -> settings.peaking = !settings.peaking);
                pick(chips, getString(R.string.camera_false_color), settings.falseColor, () -> settings.falseColor = !settings.falseColor);
                pick(chips, getString(R.string.camera_guides), settings.guides, () -> settings.guides = !settings.guides);
                pick(chips, getString(R.string.camera_level), settings.level, () -> settings.level = !settings.level);
                if (since == 0 || !settings.bakeLut) pick(chips, getString(R.string.camera_lut), settings.lut, () -> settings.lut = !settings.lut); // it can't change within a film
                break;
            case FPS:
                if (since != 0) note = R.string.camera_not_now;
                else for (int each : lens.rates(settings.height)) pick(chips, String.valueOf(each), settings.fps == each, () -> settings.fps = each);
                break;
            case SHUTTER:
                if (lens.manual) ruler = shutterDial(chips);
                else note = R.string.camera_only_auto;
                break;
            case ISO: ruler = isoDial(chips); break;
            case WHITE: ruler = whiteDial(chips); break;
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
        if (ruler != null) addRuler(sheet, ruler);
        if (ruler != null && dial == Dial.WHITE) addRuler(sheet, tintRuler());
        foot.setVisibility(View.INVISIBLE); // glass doesn't hide what stands behind it
        addPanel(sheet, beside(-1, -2, Gravity.BOTTOM), !known);
    }

    private void addPanel(View sheet, FrameLayout.LayoutParams at, boolean isNew) {
        panel = sheet;
        hud.addView(sheet, at);
        if (isNew) appear(sheet);
        show();
    }

    private void addRuler(LinearLayout sheet, View ruler) {
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, ui.dp(44));
        under.topMargin = ui.dp(10);
        sheet.addView(ruler, under);
    }

    /** A place for a panel between the bars. */
    private FrameLayout.LayoutParams beside(int width, int height, int gravity) {
        boolean wide = isWide();
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(width, height, gravity);
        int gap = ui.dp(8);
        int first = ui.dp(FIRST_BAR) + gap;
        int last = ui.dp(LAST_BARS) + gap;
        at.setMargins(wide ? first : gap, wide ? gap : first, wide ? last : gap, wide ? gap : last);
        return at;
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
        return ruler(dial, dial.name, values, every, selected, action);
    }

    private RulerView ruler(Dial dial, int name, String[] values, int every, int selected, IntConsumer action) {
        return new RulerView(this, typeface(), getString(name), values, every, selected, i -> {
            action.accept(i);
            changed();
            markChips(dial);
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

    private View whiteDial(LinearLayout chips) {
        pick(chips, getString(R.string.camera_auto), settings.autoWhite, () -> settings.autoWhite = true);
        pick(chips, getString(R.string.camera_lock), !settings.autoWhite && lens.balance == null, this::keepWhite);
        if (lens.balance == null) return null;
        String[] lights = getResources().getStringArray(R.array.camera_whites);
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
        return ruler(Dial.WHITE, names, 10, Math.round((set - WhiteBalance.MIN) / (float) KELVIN_STEP), i -> {
            keepWhite();
            settings.kelvin = WhiteBalance.MIN + i * KELVIN_STEP;
        });
    }

    private View tintRuler() {
        String[] names = new String[2 * WhiteBalance.MAX_TINT + 1];
        for (int i = 0; i < names.length; i++) names[i] = i % 10 == 0 ? getString(R.string.camera_tint_at, i - WhiteBalance.MAX_TINT) : String.valueOf(i - WhiteBalance.MAX_TINT);
        return ruler(Dial.WHITE, R.string.camera_tint, names, 10, (settings.autoWhite ? now.tint : settings.tint) + WhiteBalance.MAX_TINT, i -> {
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
        glass.remove(panel);
        panel = null;
        foot.setVisibility(View.VISIBLE);
        onPicture.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    // ---- All settings ----

    private void openSettings() {
        if (lens == null) return;
        boolean known = settingsOpen;
        removePanel();
        open = null;
        settingsOpen = true;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(20));
        FrameLayout top = new FrameLayout(this);
        TextView title = ui.label(getString(R.string.camera_settings), 17, TEXT, true);
        title.setGravity(Gravity.CENTER);
        top.addView(title, new FrameLayout.LayoutParams(-1, ui.dp(48)));
        ImageView close = iconButton(R.drawable.ic_maps_close, R.string.camera_close, this::closePanel);
        close.setBackground(new InsetDrawable(shape(FILL, 16), ui.dp(8)));
        int in = ui.dp(15);
        close.setPadding(in, in, in, in);
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        top.addView(close, new FrameLayout.LayoutParams(ui.dp(48), ui.dp(48), Gravity.END));
        page.addView(top);
        if (!lens.heights().isEmpty()) addFilmSettings(page);
        if (lens.raw) choice(section(page, R.string.camera_photos), R.string.camera_format, new String[] { "JPEG", "JPEG + DNG" }, settings.raw ? 1 : 0, i -> settings.raw = i == 1);
        addAidSettings(page);
        ui.addRow(section(page, R.string.camera_buttons), ui.row(0, 0, getString(R.string.settings_keys), null,
                () -> startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(SettingsActivity.EXTRA_KEYS, true))), 0);
        TextView about = label(getString(R.string.camera_buttons_about), 13, MUTED);
        about.setLineSpacing(0, 1.2f);
        about.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        page.addView(about);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOutlineProvider(new ViewOutlineProvider() { // the glass has these corners, too
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), ui.dp(28));
            }
        });
        scroll.setClipToOutline(true);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> settingsScroll = y);
        int before = settingsScroll;
        scroll.post(() -> scroll.scrollTo(0, before));
        glass(scroll, 28, 0, PAGE);
        onPicture.setVisibility(View.INVISIBLE);
        addPanel(scroll, beside(isWide() ? ui.dp(440) : -1, -1, Gravity.START), !known);
    }

    private void addFilmSettings(LinearLayout page) {
        LinearLayout films = section(page, R.string.camera_films);
        List<Integer> heights = lens.heights();
        String[] sizes = new String[heights.size()];
        for (int i = 0; i < sizes.length; i++) sizes[i] = height(heights.get(i));
        choice(films, R.string.camera_resolution, sizes, heights.indexOf(settings.height), i -> {
            settings.height = heights.get(i);
            fitToLens();
        });
        List<Integer> rates = lens.rates(settings.height);
        String[] names = new String[rates.size()];
        for (int i = 0; i < names.length; i++) names[i] = String.valueOf(rates.get(i));
        choice(films, R.string.camera_rate, names, rates.indexOf(settings.fps), i -> settings.fps = rates.get(i));
        if (hevc) choice(films, R.string.camera_codec, new String[] { "HEVC", "H.264" }, settings.hevc ? 0 : 1, i -> settings.hevc = i == 0);
        String[] qualities = getResources().getStringArray(R.array.camera_qualities);
        for (int i = 0; i < qualities.length; i++) {
            qualities[i] += String.format(Locale.getDefault(), " · %d Mb/s",
                    Framing.bitrate(settings.height * 16 / 9, settings.height, settings.fps, settings.hevc, i) / 1_000_000);
        }
        choice(films, R.string.camera_quality, qualities, settings.quality, i -> settings.quality = i);
        ui.addRow(films, ui.switchRow(0, 0, getString(R.string.camera_sound), settings.audio, on -> {
            settings.audio = on;
            if (on && !has(Manifest.permission.RECORD_AUDIO)) requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, REQUEST_PERMISSIONS);
            changed();
        }), 16);
        if (lens.canSteady || lens.canSteadyOptically) {
            String[] all = getResources().getStringArray(R.array.camera_steady);
            int[] modes = !lens.canSteady ? new int[] { 0, 2 } : lens.canSteadyOptically ? new int[] { 0, 1, 2 } : new int[] { 0, 1 };
            String[] shown = new String[modes.length];
            int selected = 0;
            for (int i = 0; i < modes.length; i++) {
                shown[i] = all[modes[i]];
                if (modes[i] == settings.steady || modes[i] == 2 && !lens.canSteady && settings.steady == 1) selected = i;
            }
            choice(films, R.string.camera_stabilization, shown, selected, i -> settings.steady = modes[i]);
        }
        choice(films, R.string.camera_shutter_as, getResources().getStringArray(R.array.camera_shutters), settings.showSpeed ? 1 : 0, i -> settings.showSpeed = i == 1);
    }

    private void addAidSettings(LinearLayout page) {
        LinearLayout aids = section(page, R.string.camera_monitor);
        String[] zebras = new String[ZEBRAS.length];
        int zebra = 0;
        for (int i = 0; i < zebras.length; i++) {
            zebras[i] = ZEBRAS[i] + "%";
            if (ZEBRAS[i] == settings.zebraLevel) zebra = i;
        }
        choice(aids, R.string.camera_zebra_from, zebras, zebra, i -> settings.zebraLevel = ZEBRAS[i]);
        choice(aids, R.string.camera_peaking_color, getResources().getStringArray(R.array.camera_colors), settings.peakingColor, i -> settings.peakingColor = i);
        choice(aids, R.string.camera_guide, GuidesView.GUIDES, settings.guide, i -> {
            settings.guide = i;
            settings.guides = true;
        });
        choice(aids, R.string.camera_grid, getResources().getStringArray(R.array.camera_grids), settings.grid, i -> settings.grid = i);
        String[] areas = new String[SAFE_AREAS.length];
        int area = 0;
        for (int i = 0; i < areas.length; i++) {
            areas[i] = i == 0 ? getString(R.string.camera_off) : SAFE_AREAS[i] + "%";
            if (SAFE_AREAS[i] == settings.safeArea) area = i;
        }
        choice(aids, R.string.camera_safe_area, areas, area, i -> settings.safeArea = SAFE_AREAS[i]);

        LinearLayout luts = section(page, R.string.camera_lut);
        String[] looks = getResources().getStringArray(R.array.camera_luts);
        boolean own = lutFile().exists();
        String[] all = new String[looks.length + (own ? 2 : 1)];
        System.arraycopy(looks, 0, all, 0, looks.length);
        if (own) all[looks.length] = Settings.preferences(this).getString("lutName", "LUT");
        all[all.length - 1] = getString(R.string.camera_lut_import);
        choice(luts, R.string.camera_look, all, settings.lutIndex < 0 ? looks.length : settings.lutIndex, i -> {
            if (i == all.length - 1) {
                importLut();
                return;
            }
            settings.lutIndex = i < looks.length ? i : -1;
            settings.lut = true;
            loadLut();
        });
        choice(luts, R.string.camera_lut_save, new String[] { getString(R.string.camera_lut_show), getString(R.string.camera_lut_bake) },
                settings.bakeLut ? 1 : 0, i -> settings.bakeLut = i == 1);
    }

    /** A heading, and a card for the settings under it. */
    private LinearLayout section(LinearLayout page, int name) {
        TextView header = ui.label(getString(name), 17, TEXT, true);
        header.setPadding(ui.dp(16), ui.dp(20), 0, ui.dp(10));
        page.addView(header);
        LinearLayout card = ui.group();
        card.setBackground(shape(FILL, 20));
        page.addView(card);
        return card;
    }

    /** A setting with a few values next to each other, of which one is chosen. */
    private void choice(LinearLayout card, int name, String[] values, int selected, IntConsumer action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        TextView title = label(getString(name), 17, TEXT);
        title.setPadding(0, 0, 0, ui.dp(10));
        row.addView(title);
        LinearLayout track = row();
        int edge = ui.dp(2);
        track.setPadding(edge, edge, edge, edge);
        for (int i = 0; i < values.length; i++) {
            int which = i;
            TextView part = ui.label(values[i], 13, TEXT, i == selected);
            part.setGravity(Gravity.CENTER);
            part.setPadding(ui.dp(12), 0, ui.dp(12), 0);
            part.setSelected(i == selected);
            part.setBackground(i == selected ? shape(0x40FFFFFF, 9) : null);
            part.setOnClickListener(view -> {
                action.accept(which);
                build(); // opens this page again, too
            });
            track.addView(part, new LinearLayout.LayoutParams(-2, ui.dp(36), 1));
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true); // a few values share the width
        scroll.setBackground(shape(0x33000000, 11));
        scroll.setClipToOutline(true);
        scroll.addView(track);
        row.addView(scroll);
        ui.addRow(card, row, 16);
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
            say(R.string.camera_error_lut);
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
                    say(R.string.camera_error_lut);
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
        thumbnail.setBackground(shape(FILL, 24));
        thumbnail.setVisibility(lastShot == null ? View.INVISIBLE : View.VISIBLE);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView label(CharSequence text, float size, int color) {
        return ui.label(text, size, color, false);
    }

    /** A few words on the picture. */
    private TextView fact() {
        TextView fact = ui.label("", 12, TEXT, true);
        fact.setFontFeatureSettings("tnum");
        fact.setGravity(Gravity.CENTER);
        fact.setMinHeight(ui.dp(28));
        fact.setPadding(ui.dp(11), 0, ui.dp(11), 0);
        glass(fact, 14, 0, GLASS);
        return fact;
    }

    private TextView letters(String text, int description, float size, Runnable action) {
        TextView button = ui.label(text, size, TEXT, true);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(1);
        button.setContentDescription(getString(description) + " " + text);
        givesWay(button);
        button.setOnClickListener(view -> action.run());
        return button;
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

    /** Puts frosted glass behind a view: the corners' radius and how much smaller it is than the view, in dp. */
    private void glass(View view, float corner, float smaller, float dark) {
        glass.put(view, new float[] { corner, smaller, dark });
    }

    /** Tells the viewfinder, which draws the glass, where it is. Runs before each drawing: glass follows what moves. */
    private boolean layGlass() {
        float[] all = new float[glass.size() * Viewfinder.GLASS];
        int count = 0;
        Path path = new Path();
        int[] base = new int[2];
        int[] at = new int[2];
        finder.getLocationInWindow(base);
        for (Map.Entry<View, float[]> each : glass.entrySet()) {
            View view = each.getKey();
            if (!view.isShown() || view.getWidth() == 0) continue;
            view.getLocationInWindow(at);
            float scale = view.getScaleX();
            float in = ui.dp(each.getValue()[1]) * scale;
            all[count] = at[0] - base[0] + in;
            all[count + 1] = at[1] - base[1] + in;
            all[count + 2] = at[0] - base[0] + view.getWidth() * scale - in;
            all[count + 3] = at[1] - base[1] + view.getHeight() * scale - in;
            all[count + 4] = ui.dp(each.getValue()[0]) * scale;
            all[count + 5] = each.getValue()[2];
            path.addRoundRect(all[count], all[count + 1], all[count + 2], all[count + 3], all[count + 4], all[count + 4], Path.Direction.CW);
            count += Viewfinder.GLASS;
        }
        all = Arrays.copyOf(all, count);
        if (Arrays.equals(all, laid)) return true;
        laid = all;
        finder.setGlass(all);
        guides.setGlass(path);
        return true;
    }

    /** It shrinks under a finger and springs back. */
    private static void givesWay(View view) {
        StateListAnimator both = new StateListAnimator();
        both.addState(new int[] { android.R.attr.state_pressed }, scale(view, 0.9f, 90, new DecelerateInterpolator()));
        both.addState(new int[0], scale(view, 1, 320, new OvershootInterpolator(2.5f)));
        view.setStateListAnimator(both);
    }

    private static Animator scale(View view, float to, long time, TimeInterpolator how) {
        Animator scale = ObjectAnimator.ofPropertyValuesHolder(view, PropertyValuesHolder.ofFloat(View.SCALE_X, to), PropertyValuesHolder.ofFloat(View.SCALE_Y, to));
        scale.setDuration(time).setInterpolator(how);
        return scale;
    }

    private static void appear(View view) {
        view.setAlpha(0);
        view.setScaleX(0.94f);
        view.setScaleY(0.94f);
        view.animate().alpha(1).scaleX(1).scaleY(1).setDuration(240).setInterpolator(new DecelerateInterpolator(2));
    }

    /** Tells something in a few words over the picture, for a moment. */
    private void say(int text) {
        if (notice != null) dropNotice.run();
        TextView words = ui.label(getString(text), 14, TEXT, true);
        words.setGravity(Gravity.CENTER);
        words.setMaxWidth(ui.dp(320));
        words.setPadding(ui.dp(18), ui.dp(11), ui.dp(18), ui.dp(11));
        glass(words, 20, 0, PANEL);
        FrameLayout.LayoutParams at = beside(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        at.topMargin += hud.getPaddingTop() + ui.dp(isWide() ? 40 : 76); // under the facts and the time
        root.addView(notice = words, at); // not into the hud, which may be built anew right after
        appear(words);
        words.announceForAccessibility(words.getText());
        main.postDelayed(dropNotice, 3500);
    }

    private final Runnable dropNotice = this::dropNotice;

    private void dropNotice() {
        main.removeCallbacks(dropNotice);
        root.removeView(notice);
        glass.remove(notice);
        notice = null;
    }

    private void mark(TextView chip, boolean on) {
        chip.setTextColor(on ? ACCENT : TEXT);
        chip.setBackground(shape(on ? CHOSEN : FILL, 18));
        chip.setSelected(on);
    }

    private TextView chip(String text, boolean selected, Runnable action) {
        TextView chip = ui.label(text, 13, TEXT, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        chip.setMinHeight(ui.dp(36));
        givesWay(chip);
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
        givesWay(button);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /** Shows its one child a quarter turned to the left: a row, on a screen that lies on its side. */
    @SuppressLint("ViewConstructor")
    private static final class Turned extends ViewGroup {
        Turned(Context context, View child) {
            super(context);
            child.setRotation(-90);
            addView(child);
        }

        @Override protected void onMeasure(int width, int height) {
            getChildAt(0).measure(height, width);
            setMeasuredDimension(MeasureSpec.getSize(width), MeasureSpec.getSize(height));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            View child = getChildAt(0);
            int x = (right - left - child.getMeasuredWidth()) / 2;
            int y = (bottom - top - child.getMeasuredHeight()) / 2;
            child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
        }
    }

    /** White for photos, red for films, and a red square while one is running. */
    @SuppressLint("ViewConstructor")
    private static final class ShutterButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean film;
        /** From the disc, 0, to the square that stops a film, 1. */
        private float square;

        ShutterButton(Context context, boolean film, boolean wasRunning, boolean running, int description) {
            super(context);
            this.film = film;
            square = running ? 1 : 0;
            if (wasRunning != running) {
                ValueAnimator change = ValueAnimator.ofFloat(1 - square, square).setDuration(300);
                change.addUpdateListener(at -> {
                    square = (float) at.getAnimatedValue();
                    invalidate();
                });
                change.start();
            }
            setContentDescription(context.getString(description));
            setClickable(true);
            setFocusable(true);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float middle = getWidth() / 2f;
            float unit = getWidth() / 76f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f * unit);
            paint.setColor(TEXT);
            paint.setShadowLayer(3 * unit, 0, 0, 0x80000000); // so that it is seen on white, too
            canvas.drawCircle(middle, middle, 34 * unit, paint);
            paint.clearShadowLayer();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(film ? RED : TEXT);
            float disc = isPressed() ? 26 : 29.5f;
            float half = (disc + (14 - disc) * square) * unit;
            float corner = (disc + (6 - disc) * square) * unit;
            canvas.drawRoundRect(middle - half, middle - half, middle + half, middle + half, corner, corner, paint);
        }
    }
}
