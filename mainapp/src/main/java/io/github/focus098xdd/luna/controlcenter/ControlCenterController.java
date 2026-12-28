package io.github.focus098xdd.luna.controlcenter;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import io.github.focus098xdd.luna.MediaListenerService;
import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.system.RootShell;
import io.github.focus098xdd.luna.system.ShizukuShell;
import io.github.focus098xdd.luna.ui.DesignScale;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * iOS-style control center (control_center.xml): Wi-Fi, Bluetooth, media, brightness and
 * volume over whatever is behind it, blurred (Android 12+) and lightly dimmed. MainActivity
 * shows it over the home screen; {@link AssistiveTouchService} shows it over any app in an
 * accessibility overlay window (then it is created from a service context, closes itself when
 * it opens a settings screen, and runs {@link #setOnHidden} once it has animated away).
 *
 * <p>Opening blurs the backdrop in step with the dim layer while the modules drop in from
 * slightly above, scaled down, one after another with a small overshoot; closing plays that
 * in reverse. Below Android 12 there is no blur, so the dim is darker instead. State is
 * read when the panel opens and kept live (broadcasts, network / playback callbacks and a
 * brightness observer) only while it is open.
 *
 * <p>Only available on rooted devices ({@link #isAvailable}): Android does not let a regular
 * app switch Wi-Fi or Bluetooth (Android 10+ / 13+), so the toggle circles run
 * {@code svc wifi|bluetooth enable|disable} through {@link RootShell}. Tapping the rest of a
 * module opens the system Wi-Fi panel / Bluetooth settings, which is also the fallback if
 * root is denied. Root also reads the Wi-Fi name ({@code cmd wifi status}, hidden from apps
 * without location access) and grants the "Modify system settings" app-op the brightness
 * slider needs, and enables {@link MediaListenerService} so the media card can follow the
 * active media session: song title, player app name, cover art, and play / pause / skip sent
 * straight to that player. Without that access the card falls back to media key events.
 */
public final class ControlCenterController implements ControlCenterLayout.Listener, ControlSliderView.Listener {
    /** Blurs what is behind the panel; radius 0 means sharp. */
    public interface BackdropBlur {
        void setRadius(float radiusPx);
    }

    /** Restyles a notification card after it is built (MainActivity: Liquid Glass). */
    public interface CardDecorator {
        void decorate(View card, float radiusPx);
    }

    private static final long OPEN_DURATION_MS = 360;
    private static final long CLOSE_DURATION_MS = 200;
    private static final long BACKDROP_OPEN_MS = 300;
    private static final long BACKDROP_CLOSE_MS = 240;
    /** Backdrop blur at full strength, in design units (the launchpad uses 40). */
    private static final float BACKDROP_BLUR = 20f;
    private static final long STAGGER_MS = 30;
    /** Modules start this small and this far above (design units) their resting place. */
    private static final float MODULE_START_SCALE = 0.88f;
    private static final float MODULE_START_SHIFT = -28f;
    private static final float PRESSED_SCALE = 0.9f;
    private static final int MAX_BRIGHTNESS = 255;
    private static final String VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION";
    private static final String UNKNOWN_SSID = "<unknown ssid>";
    private static final Pattern ROOT_SSID = Pattern.compile("Wifi is connected to \"(.*)\"");
    /** How long a toggle shows its new state before trusting the system state again. */
    private static final long PENDING_TOGGLE_MS = 6000;

    /** An Activity (home screen) or a themed service context (overlay over other apps). */
    private final Context context;
    private final boolean overApps;
    private final ControlCenterLayout root;
    private final View backdrop;
    private final BackdropBlur blur;
    private final float blurPx;
    private Runnable onHidden;
    private Runnable onOpen;
    private ConnectivityPanel selector;
    private MediaPanel mediaPanel;

    // Notification Center (the column on the left).
    private static final int MAX_NOTIFICATIONS = 30;
    private static final float CARD_RADIUS = 26f;
    private static final float DISMISS_FRACTION = 0.35f;
    private final DesignScale scale;
    private final LinearLayout notificationList;
    private final TextView notificationEmpty;
    private final TextView clearAll;
    private final int touchSlop;
    private CardDecorator cardDecorator;
    private boolean notificationsTracked;
    private final Runnable refreshNotifications = this::refreshNotifications;
    private final MediaListenerService.Listener notificationListener = new MediaListenerService.Listener() {
        @Override public void onListenerConnected() {
            scheduleNotificationRefresh();
        }

        @Override public void onNotificationPosted(StatusBarNotification notification,
                                                   NotificationListenerService.RankingMap ranking) {
            scheduleNotificationRefresh();
        }

        @Override public void onNotificationRemoved(StatusBarNotification notification) {
            scheduleNotificationRefresh();
        }
    };
    private final View[] modules;
    private final ImageView wifiToggle;
    private final TextView wifiStatus;
    private final ImageView bluetoothToggle;
    private final TextView bluetoothStatus;
    private final ImageView cellularToggle;
    private final TextView cellularStatus;
    private final ImageView airplaneToggle;
    private final TextView airplaneStatus;
    private final TextView mediaTitle;
    private final TextView mediaPlayer;
    private final ImageView mediaArtwork;
    private final ImageView playButton;
    private final ControlSliderView brightness;
    private final ControlSliderView volume;
    private final float moduleShiftPx;
    private final int accentColor;

    private final AudioManager audio;
    private final WifiManager wifiManager;
    private final ConnectivityManager connectivity;
    private final BluetoothAdapter bluetooth;
    private final TelephonyManager telephony;
    private final ContentResolver resolver;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean open;
    private boolean receiverRegistered;
    private Object backCallback;
    private Object backDispatcher;
    private ConnectivityManager.NetworkCallback networkCallback;
    private Object playbackCallback;
    private final MediaSessionManager sessionManager;
    private final ComponentName mediaListener;
    private boolean sessionsTracked;
    /** The media session shown in the card (null = nothing playing / no access). */
    private MediaController mediaController;
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::chooseSession;
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            refreshMedia();
        }

        @Override public void onMetadataChanged(MediaMetadata metadata) {
            refreshMedia();
        }

        @Override public void onSessionDestroyed() {
            reloadSessions();
        }
    };
    private int lastBrightnessLevel = -1;
    /** Optimistic toggle states between a tap and the system confirming it (null = none). */
    private Boolean pendingWifi;
    private Boolean pendingBluetooth;
    private Boolean pendingCellular;
    private Boolean pendingAirplane;
    /** Wi-Fi name read through root, for {@link #ssidNetwork}. */
    private Network ssidNetwork;
    private String rootSsid;
    /** 0 = backdrop sharp and undimmed, 1 = fully blurred and dimmed. */
    private float backdropProgress;
    private ValueAnimator backdropAnimator;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)) {
                refreshWifi();
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                refreshBluetooth();
            } else if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(action)) {
                pendingAirplane = null;
                refreshAirplaneMode();
            } else if (VOLUME_CHANGED_ACTION.equals(action)) {
                refreshVolume();
            }
        }
    };

    private final ContentObserver brightnessObserver = new ContentObserver(mainHandler) {
        @Override public void onChange(boolean selfChange) {
            refreshBrightness();
        }
    };

    /**
     * {@code context} is the hosting Activity, or a themed service context for the overlay
     * over other apps. {@code blur} blurs what is behind the panel; null means no blur, so the
     * dim layer is darker instead.
     */
    public ControlCenterController(Context context, ControlCenterLayout root, BackdropBlur blur,
                            DesignScale scale) {
        this.context = context;
        overApps = !(context instanceof Activity);
        this.root = root;
        this.blur = blur;
        backdrop = root.findViewById(R.id.control_backdrop);
        blurPx = scale.px(BACKDROP_BLUR);
        if (blur == null) {
            backdrop.setBackgroundColor(context.getColor(R.color.control_backdrop_no_blur));
        }
        this.scale = scale;
        FrameLayout cellularModule = quickToggleModule(R.string.control_cellular, R.drawable.cellular_5);
        FrameLayout airplaneModule = quickToggleModule(R.string.control_airplane, R.drawable.ic_airplane);
        root.addView(cellularModule, quickToggleParams(scale.isPhone() ? 195 : 200,
                scale.isPhone() ? 20 : 760, scale.isPhone() ? 512 : 440));
        root.addView(airplaneModule, quickToggleParams(scale.isPhone() ? 195 : 200,
                scale.isPhone() ? 225 : 760, scale.isPhone() ? 512 : 540));
        if (scale.isPhone()) {
            // Make room for the two extra quick toggles above the media card and sliders.
            for (int id : new int[] { R.id.control_media, R.id.control_brightness_module,
                    R.id.control_volume_module }) {
                View module = root.findViewById(id);
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) module.getLayoutParams();
                params.topMargin += scale.px(92);
                module.setLayoutParams(params);
            }
        }
        modules = new View[] {
                root.findViewById(R.id.control_wifi),
                root.findViewById(R.id.control_bluetooth),
                cellularModule,
                airplaneModule,
                root.findViewById(R.id.control_media),
                root.findViewById(R.id.control_brightness_module),
                root.findViewById(R.id.control_volume_module),
                root.findViewById(R.id.control_notifications),
        };
        // On a phone the design canvas is narrower than the screen: pin the module column to
        // the right edge (the notification column stays on the left).
        int extraWidth = scale.extraWidthPx();
        if (extraWidth > 0) {
            for (int index = 0; index < modules.length - 1; index++) {
                FrameLayout.LayoutParams params =
                        (FrameLayout.LayoutParams) modules[index].getLayoutParams();
                params.setMarginStart(params.getMarginStart() + extraWidth);
                params.leftMargin = params.getMarginStart();
                modules[index].setLayoutParams(params);
            }
        }
        notificationList = root.findViewById(R.id.control_notification_list);
        notificationEmpty = root.findViewById(R.id.control_notification_empty);
        clearAll = root.findViewById(R.id.control_notification_clear);
        clearAll.setOnClickListener(view -> clearAllNotifications());
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        wifiToggle = root.findViewById(R.id.control_wifi_toggle);
        wifiStatus = root.findViewById(R.id.control_wifi_status);
        bluetoothToggle = root.findViewById(R.id.control_bluetooth_toggle);
        bluetoothStatus = root.findViewById(R.id.control_bluetooth_status);
        cellularToggle = (ImageView) cellularModule.getChildAt(0);
        cellularStatus = (TextView) cellularModule.getChildAt(2);
        airplaneToggle = (ImageView) airplaneModule.getChildAt(0);
        airplaneStatus = (TextView) airplaneModule.getChildAt(2);
        mediaTitle = root.findViewById(R.id.control_media_title);
        mediaPlayer = root.findViewById(R.id.control_media_player);
        mediaArtwork = root.findViewById(R.id.control_media_artwork);
        mediaArtwork.setClipToOutline(true); // round the cover to the background's corners
        sessionManager = context.getSystemService(MediaSessionManager.class);
        mediaListener = MediaListenerService.component(context);
        playButton = root.findViewById(R.id.control_media_play);
        brightness = root.findViewById(R.id.control_brightness);
        volume = root.findViewById(R.id.control_volume);
        moduleShiftPx = scale.px(MODULE_START_SHIFT);
        accentColor = context.getColor(R.color.control_accent);

        audio = context.getSystemService(AudioManager.class);
        wifiManager = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        connectivity = context.getSystemService(ConnectivityManager.class);
        BluetoothManager bluetoothManager = context.getSystemService(BluetoothManager.class);
        bluetooth = bluetoothManager == null ? null : bluetoothManager.getAdapter();
        telephony = context.getSystemService(TelephonyManager.class);
        resolver = context.getContentResolver();

        root.setListener(this);
        // Slider icons sit 18 in from the slider's corner and are 24 square (design units).
        brightness.setIcon(context.getDrawable(R.drawable.ic_control_brightness), scale.px(18), scale.px(24));
        volume.setIcon(context.getDrawable(R.drawable.ic_control_volume), scale.px(18), scale.px(24));
        brightness.setListener(this);
        volume.setListener(this);

        // Circle toggles; the rest of the module opens the system settings.
        // Tapping a module (not its circle) opens Luna's own Wi-Fi / Bluetooth selector.
        selector = new ConnectivityPanel(context, root, scale, new ConnectivityPanel.Host() {
            @Override public boolean isWifiOn() {
                return pendingWifi != null ? pendingWifi : ControlCenterController.this.isWifiOn();
            }

            @Override public boolean isWifiSignInRequired() {
                return ControlCenterController.this.isWifiSignInRequired();
            }

            @Override public boolean isBluetoothOn() {
                return pendingBluetooth != null ? pendingBluetooth : ControlCenterController.this.isBluetoothOn();
            }

            @Override public void setWifiOn(boolean on) {
                if (on != isWifiOn()) toggleWifi();
            }

            @Override public void setBluetoothOn(boolean on) {
                if (on != isBluetoothOn()) toggleBluetooth();
            }

            @Override public void openWifiSettings() {
                ControlCenterController.this.openWifiSettings();
            }

            @Override public void openBluetoothSettings() {
                ControlCenterController.this.openBluetoothSettings();
            }

            @Override public void closeControlCenter() {
                close();
            }
        }, overApps, blur == null, java.util.Arrays.copyOf(modules, 7));
        modules[0].setOnClickListener(view -> selector.open(ConnectivityPanel.WIFI, modules[0]));
        modules[1].setOnClickListener(view -> selector.open(ConnectivityPanel.BLUETOOTH, modules[1]));
        modules[2].setOnClickListener(view -> toggleCellular());
        modules[3].setOnClickListener(view -> toggleAirplaneMode());
        // Tapping the media card (not its buttons) opens the big Now Playing view.
        mediaPanel = new MediaPanel(context, root, scale, new MediaPanel.Host() {
            @Override public MediaController controller() {
                return mediaController;
            }

            @Override public boolean isPlaying() {
                MediaController controller = mediaController;
                if (controller != null) return ControlCenterController.isPlaying(controller);
                return audio != null && audio.isMusicActive();
            }

            @Override public void transport(int action) {
                mediaAction(action < 0 ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        : action > 0 ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            }

            @Override public void openPlayer() {
                ControlCenterController.this.openPlayer();
            }

            @Override public String appLabel(String packageName) {
                return ControlCenterController.this.appLabel(packageName);
            }
        }, blur == null, java.util.Arrays.copyOf(modules, 7));
        modules[4].setOnClickListener(view -> mediaPanel.open(modules[4]));
        wifiToggle.setOnClickListener(view -> toggleWifi());
        bluetoothToggle.setOnClickListener(view -> toggleBluetooth());
        addPressFeedback(wifiToggle, wifiToggle);
        addPressFeedback(bluetoothToggle, bluetoothToggle);
        cellularToggle.setOnClickListener(view -> toggleCellular());
        airplaneToggle.setOnClickListener(view -> toggleAirplaneMode());
        addPressFeedback(cellularToggle, modules[2]);
        addPressFeedback(airplaneToggle, modules[3]);

        bindMediaButton(R.id.control_media_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        bindMediaButton(R.id.control_media_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        bindMediaButton(R.id.control_media_next, KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    /** Creates a quick-toggle tile with an iOS-style circle and a two-line label. */
    private FrameLayout quickToggleModule(int titleRes, int iconRes) {
        FrameLayout module = new FrameLayout(context);
        module.setBackgroundResource(R.drawable.control_module_pill);
        module.setClickable(true);
        module.setFocusable(true);

        ImageView toggle = new ImageView(context);
        toggle.setImageResource(iconRes);
        toggle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        toggle.setPadding(scale.px(17), scale.px(17), scale.px(17), scale.px(17));
        FrameLayout.LayoutParams toggleParams = new FrameLayout.LayoutParams(scale.px(60), scale.px(60));
        toggleParams.setMarginStart(scale.px(10));
        toggleParams.leftMargin = scale.px(10);
        toggleParams.topMargin = scale.px(10);
        module.addView(toggle, toggleParams);

        TextView title = new TextView(context);
        title.setText(titleRes);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(16));
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setSingleLine(true);
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, scale.px(24));
        titleParams.setMarginStart(scale.px(82));
        titleParams.leftMargin = scale.px(82);
        titleParams.topMargin = scale.px(18);
        module.addView(title, titleParams);

        TextView status = new TextView(context);
        status.setTextColor(context.getColor(R.color.control_secondary_text));
        status.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(10));
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, scale.px(14));
        statusParams.setMarginStart(scale.px(82));
        statusParams.leftMargin = scale.px(82);
        statusParams.topMargin = scale.px(47);
        module.addView(status, statusParams);
        return module;
    }

    /** Positions a generated quick-toggle tile on its device canvas. */
    private FrameLayout.LayoutParams quickToggleParams(int width, int left, int top) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(scale.px(width), scale.px(80));
        params.setMarginStart(scale.px(left));
        params.leftMargin = scale.px(left);
        params.topMargin = scale.px(top);
        return params;
    }

    /** Blurs {@code view} itself with a RenderEffect (Android 12+; null below). */
    public static BackdropBlur blurView(View view) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null;
        return radius -> view.setRenderEffect(radius < 0.5f ? null // a zero radius is invalid
                : RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
    }

    /** Runs as the panel starts to open, before anything moves (Liquid Glass snapshots home). */
    public void setOnOpen(Runnable onOpen) {
        this.onOpen = onOpen;
    }

    /** Runs once the panel has finished closing and is hidden. */
    public void setOnHidden(Runnable onHidden) {
        this.onHidden = onHidden;
    }

    /** The control center is only offered on rooted devices (an {@code su} binary exists). */
    public static boolean isAvailable() {
        return RootShell.isSuInstalled() || ShizukuShell.isBinderAvailable();
    }

    /** True while the control center is shown. */
    public boolean isOpen() {
        return open;
    }

    /** Shows the panel: refreshes state, starts live updates, blurs the backdrop and drops the modules in. */
    public void open() {
        if (open) return;
        open = true;
        boolean fromHidden = root.getVisibility() != View.VISIBLE;
        if (onOpen != null && fromHidden) onOpen.run();
        refreshAll();
        registerUpdates();
        registerBack();
        root.setVisibility(View.VISIBLE);

        animateBackdrop(1f, BACKDROP_OPEN_MS, new DecelerateInterpolator(), null);

        for (int index = 0; index < modules.length; index++) {
            View module = modules[index];
            module.animate().cancel();
            if (fromHidden) {
                module.setAlpha(0f);
                module.setScaleX(MODULE_START_SCALE);
                module.setScaleY(MODULE_START_SCALE);
                module.setTranslationY(moduleShiftPx);
            }
            module.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay(index * STAGGER_MS)
                    .setDuration(OPEN_DURATION_MS)
                    .setInterpolator(new OvershootInterpolator(1.1f))
                    .start();
        }
    }

    /** The opening played backwards: modules lift away last-first, then the backdrop fades. */
    public void close() {
        if (!open) return;
        open = false;
        selector.close(false);
        mediaPanel.close(false);
        pendingWifi = null;
        pendingBluetooth = null;
        unregisterUpdates();
        unregisterBack();

        int last = modules.length - 1;
        for (int index = 0; index <= last; index++) {
            View module = modules[index];
            module.animate().cancel();
            module.animate()
                    .alpha(0f)
                    .scaleX(MODULE_START_SCALE).scaleY(MODULE_START_SCALE)
                    .translationY(moduleShiftPx)
                    .setStartDelay((last - index) * STAGGER_MS / 2)
                    .setDuration(CLOSE_DURATION_MS)
                    .setInterpolator(new AccelerateInterpolator())
                    .start();
        }
        animateBackdrop(0f, BACKDROP_CLOSE_MS, new AccelerateInterpolator(), () -> {
            if (open) return;
            root.setVisibility(View.GONE);
            if (onHidden != null) onHidden.run();
        });
    }

    /** Animates the backdrop blur and the dim layer together, from wherever they are now. */
    private void animateBackdrop(float target, long duration, TimeInterpolator interpolator,
                                 Runnable onEnd) {
        if (backdropAnimator != null) backdropAnimator.cancel();
        ValueAnimator animator = ValueAnimator.ofFloat(backdropProgress, target);
        animator.setDuration(duration);
        animator.setInterpolator(interpolator);
        animator.addUpdateListener(update -> setBackdropProgress((float) update.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override public void onAnimationEnd(Animator animation) {
                if (!cancelled && onEnd != null) onEnd.run();
            }
        });
        backdropAnimator = animator;
        animator.start();
    }

    /** Applies the backdrop dim and blur for progress 0 (none) to 1 (full). */
    private void setBackdropProgress(float progress) {
        backdropProgress = progress;
        backdrop.setAlpha(progress);
        if (blur != null) blur.setRadius(progress * blurPx);
    }

    /** Coming back from a settings screen opened from here: re-read everything. */
    public void onResume() {
        if (open) refreshAll();
    }

    /** Blank-space tap, swipe up or Back: first back out of a selector, then close. */
    @Override public void onDismissRequested() {
        if (selector.isOpen()) {
            selector.close(true);
        } else if (mediaPanel.isOpen()) {
            mediaPanel.close(true);
        } else {
            close();
        }
    }

    // ---- Sliders ----

    /** Slider touched; for brightness, makes sure Luna may write the system brightness. */
    @Override public boolean onStartTracking(ControlSliderView slider) {
        if (slider == brightness && !Settings.System.canWrite(context)) {
            // Grant the app-op through root; writes start working mid-drag once it lands.
            RootShell.run("appops set " + context.getPackageName() + " WRITE_SETTINGS allow",
                    (success, output) -> {
                        if (!Settings.System.canWrite(context)) requestWriteSettings();
                    });
        }
        return true;
    }

    /** Opens the system screen to allow "Modify system settings" (when root could not grant it). */
    private void requestWriteSettings() {
        Toast.makeText(context, R.string.control_brightness_permission, Toast.LENGTH_LONG).show();
        startSafely(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:" + context.getPackageName())));
    }

    /** Applies a slider position to the screen brightness or media volume. */
    @Override public void onValueChanged(ControlSliderView slider, float value) {
        if (slider == brightness) {
            // Squared so the low end, where the eye is most sensitive, gets more travel.
            int level = Math.max(1, Math.round(value * value * MAX_BRIGHTNESS));
            if (level == lastBrightnessLevel) return;
            lastBrightnessLevel = level;
            try {
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level);
            } catch (SecurityException e) {
                lastBrightnessLevel = -1; // not granted yet; retry on the next move
            }
        } else if (slider == volume && audio != null) {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int index = Math.round(value * max);
            if (index == audio.getStreamVolume(AudioManager.STREAM_MUSIC)) return;
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0);
            } catch (SecurityException ignored) { } // e.g. Do Not Disturb restrictions
        }
    }

    /** Slider released: re-reads the real value so the slider settles on it. */
    @Override public void onStopTracking(ControlSliderView slider) {
        if (slider == brightness) refreshBrightness(); else refreshVolume();
    }

    // ---- State ----

    /** Re-reads notifications, Wi-Fi, Bluetooth, media, brightness and volume. */
    private void refreshAll() {
        refreshNotifications();
        refreshWifi();
        refreshBluetooth();
        refreshCellular();
        refreshAirplaneMode();
        refreshMedia();
        refreshBrightness();
        refreshVolume();
    }

    /** Updates the Wi-Fi module (toggle, network name or status) and the open selector. */
    private void refreshWifi() {
        boolean actual = isWifiOn();
        if (pendingWifi != null && pendingWifi == actual) pendingWifi = null;
        boolean on = pendingWifi != null ? pendingWifi : actual;
        Network network = on ? activeWifiNetwork() : null;
        setToggle(wifiToggle, on);
        if (selector != null) selector.onRadiosChanged();
        if (!on) {
            wifiStatus.setText(R.string.control_off);
        } else if (network == null) {
            wifiStatus.setText(R.string.control_not_connected);
        } else {
            String ssid = currentSsid();
            if (ssid == null) ssid = rootSsidFor(network);
            if (ssid != null) wifiStatus.setText(ssid); else wifiStatus.setText(R.string.control_connected);
        }
    }

    /** Enabled or turning on. */
    private boolean isWifiOn() {
        if (wifiManager == null) return false;
        int state = wifiManager.getWifiState();
        return state == WifiManager.WIFI_STATE_ENABLED || state == WifiManager.WIFI_STATE_ENABLING;
    }

    /** The default network if it is Wi-Fi, else null. */
    private Network activeWifiNetwork() {
        if (connectivity == null) return null;
        Network active = connectivity.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : connectivity.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? active : null;
    }

    /** Whether Android has identified a connected Wi-Fi network as requiring captive-portal sign-in. */
    private boolean isWifiSignInRequired() {
        if (connectivity == null) return false;
        Network active = connectivity.getActiveNetwork();
        if (requiresWifiSignIn(active)) return true;
        for (Network network : connectivity.getAllNetworks()) {
            if (requiresWifiSignIn(network)) return true;
        }
        return false;
    }

    /** Whether the given network is Wi-Fi and has an unresolved captive portal. */
    private boolean requiresWifiSignIn(Network network) {
        if (network == null) return false;
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
    }

    /** The Wi-Fi name from {@code cmd wifi status}, asked through root once per network. */
    private String rootSsidFor(Network network) {
        if (network.equals(ssidNetwork)) return rootSsid;
        ssidNetwork = network;
        rootSsid = null;
        RootShell.run("cmd wifi status", (success, output) -> {
            Matcher match = ROOT_SSID.matcher(output);
            if (!success || !match.find() || !network.equals(ssidNetwork)) return;
            rootSsid = match.group(1);
            refreshWifi();
        });
        return null;
    }

    /** The network name, or null when Android hides it (it needs location access). */
    @SuppressWarnings("deprecation") // getConnectionInfo still reports the SSID when allowed.
    private String currentSsid() {
        try {
            WifiInfo info = wifiManager.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid == null || ssid.isEmpty() || UNKNOWN_SSID.equals(ssid)) return null;
            if (ssid.length() > 1 && ssid.startsWith("\"") && ssid.endsWith("\"")) {
                ssid = ssid.substring(1, ssid.length() - 1);
            }
            return ssid;
        } catch (SecurityException e) {
            return null;
        }
    }

    /** Joined or left a network: update the module and the open Wi-Fi selector's checkmark. */
    private void onNetworkSwitched() {
        refreshWifi();
        refreshCellular();
        selector.onWifiNetworkChanged();
    }

    /** Updates the Bluetooth module (toggle, icon, on / off) and the open selector. */
    private void refreshBluetooth() {
        boolean actual = isBluetoothOn();
        if (pendingBluetooth != null && pendingBluetooth == actual) pendingBluetooth = null;
        boolean enabled = pendingBluetooth != null ? pendingBluetooth : actual;
        setToggle(bluetoothToggle, enabled);
        bluetoothToggle.setImageResource(enabled ? R.drawable.ic_bluetooth_on : R.drawable.ic_bluetooth_off);
        bluetoothStatus.setText(enabled ? R.string.control_on : R.string.control_off);
        if (selector != null) selector.onRadiosChanged();
    }

    /** Updates the mobile data tile. */
    private void refreshCellular() {
        boolean enabled = pendingCellular != null ? pendingCellular : isCellularOn();
        setToggle(cellularToggle, enabled);
        cellularToggle.setImageResource(R.drawable.cellular_5);
        cellularStatus.setText(enabled ? R.string.control_on : R.string.control_off);
    }

    /** Updates the airplane mode tile. */
    private void refreshAirplaneMode() {
        boolean enabled = pendingAirplane != null ? pendingAirplane : isAirplaneModeOn();
        setToggle(airplaneToggle, enabled);
        airplaneStatus.setText(enabled ? R.string.control_on : R.string.control_off);
    }

    /** Whether mobile data is enabled, using the public API when the device permits it. */
    @SuppressLint("MissingPermission")
    private boolean isCellularOn() {
        try {
            if (telephony != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                return telephony.isDataEnabled();
            }
        } catch (SecurityException ignored) { }
        return Settings.Global.getInt(resolver, "mobile_data", 1) != 0;
    }

    /** Whether airplane mode is enabled. */
    private boolean isAirplaneModeOn() {
        return Settings.Global.getInt(resolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
    }

    /** On or turning on. */
    @SuppressLint("MissingPermission") // BLUETOOTH is declared up to API 30; not needed after.
    private boolean isBluetoothOn() {
        try {
            int state = bluetooth == null ? BluetoothAdapter.STATE_OFF : bluetooth.getState();
            return state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON;
        } catch (SecurityException e) {
            return false;
        }
    }

    /** Updates the media card and the big Now Playing view. */
    private void refreshMedia() {
        refreshMediaCard();
        if (mediaPanel != null) mediaPanel.onMediaChanged();
    }

    /** Shows the session's title, player, cover and play / pause state on the media card. */
    private void refreshMediaCard() {
        MediaController controller = mediaController;
        if (controller == null) {
            // No session access (or nothing has a session): only "is something playing".
            boolean playing = audio != null && audio.isMusicActive();
            mediaTitle.setText(playing ? R.string.control_playing : R.string.control_not_playing);
            mediaPlayer.setText(null);
            mediaArtwork.setImageDrawable(null);
            playButton.setImageResource(playing ? R.drawable.ic_track_pause : R.drawable.ic_track_play);
            return;
        }
        MediaMetadata metadata = controller.getMetadata();
        String player = appLabel(controller.getPackageName());
        String title = metadataText(metadata, MediaMetadata.METADATA_KEY_TITLE,
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        mediaTitle.setText(title != null ? title : player);
        mediaPlayer.setText(player);
        mediaArtwork.setImageBitmap(metadataBitmap(metadata));
        playButton.setImageResource(isPlaying(controller) ? R.drawable.ic_track_pause : R.drawable.ic_track_play);
    }

    /** True if the session is playing, buffering or connecting. */
    public static boolean isPlaying(MediaController controller) {
        PlaybackState state = controller.getPlaybackState();
        if (state == null) return false;
        int code = state.getState();
        return code == PlaybackState.STATE_PLAYING || code == PlaybackState.STATE_BUFFERING
                || code == PlaybackState.STATE_CONNECTING;
    }

    /** The first non-empty text among keys in metadata, or null. */
    public static String metadataText(MediaMetadata metadata, String... keys) {
        if (metadata == null) return null;
        for (String key : keys) {
            CharSequence value = metadata.getText(key);
            if (value != null && value.length() > 0) return value.toString();
        }
        return null;
    }

    /** Song cover / video thumbnail: art, then album art, then the session's display icon. */
    public static Bitmap metadataBitmap(MediaMetadata metadata) {
        if (metadata == null) return null;
        for (String key : new String[] { MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON }) {
            Bitmap bitmap = metadata.getBitmap(key);
            if (bitmap != null) return bitmap;
        }
        return null;
    }

    /** The app name for a package, or the package name if it is not installed. */
    private String appLabel(String packageName) {
        PackageManager pm = context.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }

    // ---- Media sessions ----

    /** True if Luna's notification listener has access (needed to read media sessions). */
    private boolean hasListenerAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            NotificationManager notifications = context.getSystemService(NotificationManager.class);
            return notifications != null && notifications.isNotificationListenerAccessGranted(mediaListener);
        }
        String enabled = Settings.Secure.getString(resolver, "enabled_notification_listeners");
        return enabled != null && enabled.contains(mediaListener.flattenToString());
    }

    /** Starts following media sessions, first enabling Luna's listener through root if needed. */
    private void trackSessions() {
        if (sessionManager == null || sessionsTracked) return;
        if (!hasListenerAccess()) {
            RootShell.run("cmd notification allow_listener " + mediaListener.flattenToString(),
                    (success, output) -> {
                        if (open && hasListenerAccess()) trackSessions();
                    });
            return;
        }
        try {
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, mediaListener, mainHandler);
            sessionsTracked = true;
            reloadSessions();
        } catch (SecurityException ignored) { }
    }

    /** Stops following media sessions and clears the shown one. */
    private void untrackSessions() {
        if (sessionsTracked) {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            sessionsTracked = false;
        }
        setMediaController(null);
    }

    /** Re-reads the active media sessions and picks one to show. */
    private void reloadSessions() {
        if (!sessionsTracked) return;
        try {
            chooseSession(sessionManager.getActiveSessions(mediaListener));
        } catch (SecurityException e) {
            setMediaController(null);
        }
    }

    /** The playing session if there is one, otherwise the most recently active one. */
    private void chooseSession(List<MediaController> controllers) {
        MediaController chosen = null;
        if (controllers != null) {
            for (MediaController controller : controllers) {
                if (isPlaying(controller)) {
                    chosen = controller;
                    break;
                }
            }
            if (chosen == null && !controllers.isEmpty()) chosen = controllers.get(0);
        }
        setMediaController(chosen);
    }

    /** Switches the shown session (re-registering its callback) and refreshes the media views. */
    private void setMediaController(MediaController controller) {
        boolean same = controller != null && mediaController != null
                && controller.getSessionToken().equals(mediaController.getSessionToken());
        if (!same) {
            if (mediaController != null) mediaController.unregisterCallback(mediaCallback);
            mediaController = controller;
            if (controller != null) controller.registerCallback(mediaCallback, mainHandler);
        }
        refreshMedia();
    }

    /** Moves the brightness slider to the system brightness. */
    private void refreshBrightness() {
        int level = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, MAX_BRIGHTNESS / 2);
        brightness.setValue((float) Math.sqrt(Math.max(0, level) / (float) MAX_BRIGHTNESS));
    }

    /** Moves the volume slider to the media volume. */
    private void refreshVolume() {
        if (audio == null) return;
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int current = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        volume.setValue(max <= 0 ? 0f : current / (float) max);
    }

    /** "On" is a solid light circle with a blue icon; "off" is a 50% circle with a white icon. */
    private void setToggle(ImageView toggle, boolean on) {
        toggle.setBackgroundResource(on ? R.drawable.control_toggle_on : R.drawable.control_toggle_off);
        toggle.setImageTintList(on ? ColorStateList.valueOf(accentColor) : null);
    }

    // ---- Live updates while open ----

    /** Starts the live updates used while open (broadcasts, network, brightness, sessions, notifications). */
    private void registerUpdates() {
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION);
            filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
            filter.addAction(VOLUME_CHANGED_ACTION);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                context.registerReceiver(stateReceiver, filter);
            }
            receiverRegistered = true;
        }
        resolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessObserver);

        if (connectivity != null && networkCallback == null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    mainHandler.post(ControlCenterController.this::onNetworkSwitched);
                }

                @Override public void onLost(Network network) {
                    mainHandler.post(ControlCenterController.this::onNetworkSwitched);
                }

                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    mainHandler.post(() -> {
                        refreshWifi();
                        refreshCellular();
                    });
                }
            };
            try {
                connectivity.registerDefaultNetworkCallback(networkCallback);
            } catch (RuntimeException e) {
                networkCallback = null;
            }
        }

        trackSessions();
        if (!notificationsTracked) {
            MediaListenerService.addListener(notificationListener);
            notificationsTracked = true;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audio != null && playbackCallback == null) {
            AudioManager.AudioPlaybackCallback callback = new AudioManager.AudioPlaybackCallback() {
                @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    // A player may start or stop without the session list changing.
                    if (sessionsTracked) reloadSessions(); else refreshMedia();
                }
            };
            audio.registerAudioPlaybackCallback(callback, mainHandler);
            playbackCallback = callback;
        }
    }

    /** Stops every live update started by registerUpdates. */
    private void unregisterUpdates() {
        if (receiverRegistered) {
            context.unregisterReceiver(stateReceiver);
            receiverRegistered = false;
        }
        resolver.unregisterContentObserver(brightnessObserver);
        if (networkCallback != null) {
            try {
                connectivity.unregisterNetworkCallback(networkCallback);
            } catch (IllegalArgumentException ignored) { }
            networkCallback = null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playbackCallback != null) {
            audio.unregisterAudioPlaybackCallback((AudioManager.AudioPlaybackCallback) playbackCallback);
            playbackCallback = null;
        }
        untrackSessions();
        if (notificationsTracked) {
            MediaListenerService.removeListener(notificationListener);
            notificationsTracked = false;
        }
        mainHandler.removeCallbacksAndMessages(null);
    }

    // ---- Notification Center ----

    /** Restyles notification cards and the selector / media panels (Liquid Glass on the home screen). */
    public void setCardDecorator(CardDecorator decorator) {
        cardDecorator = decorator;
        selector.setDecorator(decorator);
        mediaPanel.setDecorator(decorator);
    }

    /** Rebuilds the notification list soon (coalesces bursts of changes). */
    private void scheduleNotificationRefresh() {
        if (!open) return;
        mainHandler.removeCallbacks(refreshNotifications);
        mainHandler.post(refreshNotifications);
    }

    /** Rebuilds the cards: newest first, only notifications a person would swipe away. */
    private void refreshNotifications() {
        notificationList.removeAllViews();
        boolean access = MediaListenerService.hasAccess(context);
        List<StatusBarNotification> shown = new ArrayList<>();
        if (access) {
            for (StatusBarNotification notification : MediaListenerService.active()) {
                if (isListed(notification)) shown.add(notification);
            }
            shown.sort((a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
        }
        int gap = scale.px(10);
        for (int index = 0; index < shown.size() && index < MAX_NOTIFICATIONS; index++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = gap;
            notificationList.addView(notificationCard(shown.get(index)), params);
        }
        boolean empty = shown.isEmpty();
        notificationEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        notificationEmpty.setText(access ? R.string.notification_none : R.string.notification_access_off);
        if (access) {
            notificationEmpty.setOnClickListener(null);
            notificationEmpty.setClickable(false);
        } else {
            notificationEmpty.setOnClickListener(view ->
                    MediaListenerService.requestAccess(context, this::scheduleNotificationRefresh));
        }
        clearAll.setVisibility(empty ? View.INVISIBLE : View.VISIBLE);
    }

    /** True for notifications the list shows: clearable, not ongoing, not a summary, not Luna's. */
    private boolean isListed(StatusBarNotification posted) {
        Notification notification = posted.getNotification();
        if (posted.isOngoing() || !posted.isClearable()) return false;
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;
        if (context.getPackageName().equals(posted.getPackageName())) return false;
        CharSequence title = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
        return !TextUtils.isEmpty(title) || !TextUtils.isEmpty(text);
    }

    /** App icon, app name and time, then the title and up to three lines of text. */
    private View notificationCard(StatusBarNotification posted) {
        Notification notification = posted.getNotification();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = scale.px(16);
        card.setPadding(pad, scale.px(14), pad, scale.px(16));
        float radius = scale.px(CARD_RADIUS);
        // Without a blurred backdrop (over other apps) see-through cards would be unreadable.
        int[] colors = blur != null
                ? new int[] { context.getColor(R.color.control_glass_top), context.getColor(R.color.control_glass_bottom) }
                : new int[] { 0xF2343438, 0xF5242426 };
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        background.setCornerRadius(radius);
        background.setStroke(Math.max(1, scale.dp(1)), 0x2EFFFFFF);
        card.setBackground(background);
        card.setClickable(true);

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(appIcon(posted.getPackageName()));
        header.addView(icon, new LinearLayout.LayoutParams(scale.px(20), scale.px(20)));
        TextView app = cardText(appLabel(posted.getPackageName()), 12, 0xB3FFFFFF, false, 1);
        app.setPadding(scale.px(8), 0, scale.px(8), 0);
        header.addView(app, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        header.addView(cardText(postedAgo(posted.getPostTime()), 12, 0xB3FFFFFF, false, 1));
        card.addView(header);

        CharSequence title = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (!TextUtils.isEmpty(title)) {
            TextView titleView = cardText(title, 15, Color.WHITE, true, 1);
            titleView.setPadding(0, scale.px(8), 0, 0);
            card.addView(titleView);
        }
        if (!TextUtils.isEmpty(text)) {
            TextView textView = cardText(text, 14, 0xE6FFFFFF, false, 3);
            textView.setPadding(0, scale.px(3), 0, 0);
            card.addView(textView);
        }

        card.setOnClickListener(view -> {
            boolean sent = MediaListenerService.send(context, notification.contentIntent);
            if (sent && (notification.flags & Notification.FLAG_AUTO_CANCEL) != 0) {
                MediaListenerService.dismiss(posted.getKey());
            }
            close();
        });
        card.setOnTouchListener(new SwipeToDismiss(posted.getKey()));
        if (cardDecorator != null) cardDecorator.decorate(card, radius);
        return card;
    }

    /** Drag a card sideways; past a third of its width it flies off and is dismissed. */
    private final class SwipeToDismiss implements View.OnTouchListener {
        private final String key;
        private float downX;
        private float downY;
        private boolean dragging;

        /** Swipe handling for the card of the notification with this key. */
        SwipeToDismiss(String key) {
            this.key = key;
        }

        /** Follows a sideways drag and dismisses past a third of the width; taps still click. */
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouch(View card, MotionEvent event) {
            float dx = event.getRawX() - downX;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    dragging = false;
                    card.animate().cancel();
                    return false; // the card still gets its press and click
                case MotionEvent.ACTION_MOVE:
                    float dy = event.getRawY() - downY;
                    if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true;
                        card.getParent().requestDisallowInterceptTouchEvent(true);
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        card.onTouchEvent(cancel); // no click after a drag
                        cancel.recycle();
                    }
                    if (!dragging) return false;
                    card.setTranslationX(dx);
                    card.setAlpha(1f - Math.min(1f, Math.abs(dx) / card.getWidth()) * 0.7f);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!dragging) return false;
                    dragging = false;
                    boolean dismiss = event.getActionMasked() == MotionEvent.ACTION_UP
                            && Math.abs(dx) > card.getWidth() * DISMISS_FRACTION;
                    if (dismiss) {
                        card.animate().translationX(Math.signum(dx) * card.getWidth()).alpha(0f)
                                .setDuration(180).setInterpolator(new AccelerateInterpolator())
                                .withEndAction(() -> {
                                    notificationList.removeView(card);
                                    MediaListenerService.dismiss(key);
                                }).start();
                    } else {
                        card.animate().translationX(0f).alpha(1f).setDuration(220)
                                .setInterpolator(new OvershootInterpolator(1.2f)).start();
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    /** The cards slide away one after another, then everything clearable is dismissed. */
    private void clearAllNotifications() {
        int count = notificationList.getChildCount();
        for (int index = 0; index < count; index++) {
            View card = notificationList.getChildAt(index);
            card.animate().translationX(-card.getWidth()).alpha(0f)
                    .setStartDelay(index * 35L).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator()).start();
        }
        mainHandler.postDelayed(() -> {
            MediaListenerService.dismissAll();
            refreshNotifications();
        }, count * 35L + 220);
    }

    /** "now" or a short relative time such as "5 min ago". */
    private String postedAgo(long postTime) {
        long now = System.currentTimeMillis();
        if (now - postTime < DateUtils.MINUTE_IN_MILLIS) return context.getString(R.string.notification_now);
        return DateUtils.getRelativeTimeSpanString(postTime, now, DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE).toString();
    }

    /** The app icon for a package, or null. */
    private Drawable appIcon(String packageName) {
        try {
            return context.getPackageManager().getApplicationIcon(packageName);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** A notification card text view in design units, up to maxLines lines. */
    private TextView cardText(CharSequence text, float sizeDesign, int color, boolean bold, int maxLines) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(sizeDesign));
        view.setMaxLines(maxLines);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setTypeface(context.getResources().getFont(R.font.inter), bold ? Typeface.BOLD : Typeface.NORMAL);
        }
        return view;
    }

    // ---- Actions ----

    /** Switches Wi-Fi with root, showing the new state right away (system settings if root is denied). */
    private void toggleWifi() {
        boolean target = !(pendingWifi != null ? pendingWifi : isWifiOn());
        pendingWifi = target;
        refreshWifi(); // show the new state right away, like iOS
        RootShell.run("svc wifi " + (target ? "enable" : "disable"), (success, output) -> {
            if (!success) {
                pendingWifi = null;
                refreshWifi();
                openWifiSettings(); // root denied: let the system panel do it
                return;
            }
            mainHandler.postDelayed(() -> {
                pendingWifi = null;
                refreshWifi();
            }, PENDING_TOGGLE_MS);
        });
    }

    /** Switches Bluetooth with root, showing the new state right away (settings if root is denied). */
    private void toggleBluetooth() {
        boolean target = !(pendingBluetooth != null ? pendingBluetooth : isBluetoothOn());
        pendingBluetooth = target;
        refreshBluetooth();
        RootShell.run("svc bluetooth " + (target ? "enable" : "disable"), (success, output) -> {
            if (!success) {
                pendingBluetooth = null;
                refreshBluetooth();
                openBluetoothSettings();
                return;
            }
            mainHandler.postDelayed(() -> {
                pendingBluetooth = null;
                refreshBluetooth();
            }, PENDING_TOGGLE_MS);
        });
    }

    /** Switches mobile data through root or Shizuku and updates the tile optimistically. */
    private void toggleCellular() {
        boolean target = !(pendingCellular != null ? pendingCellular : isCellularOn());
        pendingCellular = target;
        refreshCellular();
        RootShell.run("svc data " + (target ? "enable" : "disable"), (success, output) -> {
            if (!success) {
                pendingCellular = null;
                refreshCellular();
                openConnectivitySettings();
                return;
            }
            mainHandler.postDelayed(() -> {
                pendingCellular = null;
                refreshCellular();
            }, PENDING_TOGGLE_MS);
        });
    }

    /** Switches airplane mode through root or Shizuku so Android can update every radio. */
    private void toggleAirplaneMode() {
        boolean target = !(pendingAirplane != null ? pendingAirplane : isAirplaneModeOn());
        pendingAirplane = target;
        refreshAirplaneMode();
        // The first is for Android 11 and later. Only root may send the broadcast, Shizuku's shell may not.
        RootShell.run("cmd connectivity airplane-mode " + (target ? "enable" : "disable")
                + " || { settings put global airplane_mode_on " + (target ? "1" : "0")
                + "; am broadcast -a android.intent.action.AIRPLANE_MODE --ez state " + target + "; }",
                (success, output) -> {
                    if (!success) {
                        pendingAirplane = null;
                        refreshAirplaneMode();
                        openConnectivitySettings();
                        return;
                    }
                    mainHandler.postDelayed(() -> {
                        pendingAirplane = null;
                        refreshAirplaneMode();
                        refreshWifi();
                        refreshBluetooth();
                    }, PENDING_TOGGLE_MS);
                });
    }

    /** Opens the Android Internet panel when a radio toggle cannot be changed here. */
    private void openConnectivitySettings() {
        Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                : new Intent(Settings.ACTION_WIRELESS_SETTINGS);
        startSafely(intent);
    }

    /** Opens the system Bluetooth settings. */
    private void openBluetoothSettings() {
        startSafely(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
    }

    /** Opens the system Wi-Fi panel (Android 10+) or settings. */
    private void openWifiSettings() {
        Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? new Intent(Settings.Panel.ACTION_WIFI)
                : new Intent(Settings.ACTION_WIFI_SETTINGS);
        startSafely(intent);
    }

    /** Makes a media card button send its media action, with press feedback. */
    private void bindMediaButton(int viewId, int keyCode) {
        View button = root.findViewById(viewId);
        button.setOnClickListener(view -> mediaAction(keyCode));
        addPressFeedback(button, button);
    }

    /** Previous / play-pause / next for the shown player, or a media key without a session. */
    private void mediaAction(int keyCode) {
        MediaController controller = mediaController;
        if (controller != null) {
            // Talk to the shown player directly; its callback updates the card.
            MediaController.TransportControls controls = controller.getTransportControls();
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                controls.skipToPrevious();
            } else if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                controls.skipToNext();
            } else if (isPlaying(controller)) {
                controls.pause();
            } else {
                controls.play();
            }
            return;
        }
        sendMediaKey(keyCode);
        // Players update their state a moment after the key event.
        mainHandler.postDelayed(this::refreshMedia, 400);
    }

    /** The player's own screen (its session activity, else its launcher), then close. */
    private void openPlayer() {
        MediaController controller = mediaController;
        if (controller == null) return;
        android.app.PendingIntent session = controller.getSessionActivity();
        if (session == null || !MediaListenerService.send(context, session)) {
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(controller.getPackageName());
            if (launch == null) return;
            startSafely(launch);
        }
        close();
    }

    /** Sends a media key press to whatever is playing (when there is no session). */
    private void sendMediaKey(int keyCode) {
        if (audio == null) return;
        long now = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    /** Shrinks {@code target} while {@code touched} is pressed; the click still goes through. */
    @SuppressLint("ClickableViewAccessibility")
    private static void addPressFeedback(View touched, View target) {
        touched.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                target.animate().scaleX(PRESSED_SCALE).scaleY(PRESSED_SCALE)
                        .setStartDelay(0).setDuration(90).setInterpolator(new DecelerateInterpolator()).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                target.animate().scaleX(1f).scaleY(1f)
                        .setStartDelay(0).setDuration(220).setInterpolator(new OvershootInterpolator(2f)).start();
            }
            return false;
        });
    }

    /** Over other apps the panel gets out of the way of the screen it opens. */
    private void startSafely(Intent intent) {
        if (overApps) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException ignored) {
            return;
        }
        if (overApps) close();
    }

    /** Back closes the panel. Uses the dispatcher of the window the panel is in (the overlay
     *  window may not be attached yet when it opens, so it waits for that). */
    private void registerBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null || !open) return;
        OnBackInvokedDispatcher dispatcher = root.findOnBackInvokedDispatcher();
        if (dispatcher == null) {
            root.post(this::registerBack); // runs once the view is attached
            return;
        }
        OnBackInvokedCallback callback = this::onDismissRequested;
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
        backCallback = callback;
        backDispatcher = dispatcher;
    }

    /** Stops handling Back. */
    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback == null) return;
        ((OnBackInvokedDispatcher) backDispatcher).unregisterOnBackInvokedCallback(
                (OnBackInvokedCallback) backCallback);
        backCallback = null;
        backDispatcher = null;
    }
}
