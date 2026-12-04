package io.github.focus098xdd.luna;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.app.NotificationManager;
import android.graphics.Bitmap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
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
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * iOS-style control center (control_center.xml): Wi-Fi, Bluetooth, media, brightness and
 * volume over the home screen itself, blurred (Android 12+) and lightly dimmed.
 *
 * <p>Opening blurs the home screen in step with the dim layer while the modules drop in from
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
final class ControlCenterController implements ControlCenterLayout.Listener, ControlSliderView.Listener {
    private static final long OPEN_DURATION_MS = 360;
    private static final long CLOSE_DURATION_MS = 200;
    private static final long BACKDROP_OPEN_MS = 300;
    private static final long BACKDROP_CLOSE_MS = 240;
    /** Home-screen blur at full strength, in design units (the launchpad uses 40). */
    private static final float HOME_BLUR = 20f;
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

    private final Activity activity;
    private final ControlCenterLayout root;
    private final View backdrop;
    private final View homeContent;
    private final float homeBlurPx;
    private final View[] modules;
    private final ImageView wifiToggle;
    private final TextView wifiStatus;
    private final ImageView bluetoothToggle;
    private final TextView bluetoothStatus;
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
    private final ContentResolver resolver;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean open;
    private boolean receiverRegistered;
    private Object backCallback;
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
    /** Wi-Fi name read through root, for {@link #ssidNetwork}. */
    private Network ssidNetwork;
    private String rootSsid;
    /** 0 = home screen sharp and undimmed, 1 = fully blurred and dimmed. */
    private float backdropProgress;
    private ValueAnimator backdropAnimator;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)) {
                refreshWifi();
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                refreshBluetooth();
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

    /** {@code homeContent} is the home-screen layer that gets blurred behind the panel. */
    ControlCenterController(Activity activity, ControlCenterLayout root, View homeContent,
                            DesignScale scale) {
        this.activity = activity;
        this.root = root;
        this.homeContent = homeContent;
        backdrop = root.findViewById(R.id.control_backdrop);
        homeBlurPx = scale.px(HOME_BLUR);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            backdrop.setBackgroundColor(activity.getColor(R.color.control_backdrop_no_blur));
        }
        modules = new View[] {
                root.findViewById(R.id.control_wifi),
                root.findViewById(R.id.control_bluetooth),
                root.findViewById(R.id.control_media),
                root.findViewById(R.id.control_brightness_module),
                root.findViewById(R.id.control_volume_module),
        };
        wifiToggle = root.findViewById(R.id.control_wifi_toggle);
        wifiStatus = root.findViewById(R.id.control_wifi_status);
        bluetoothToggle = root.findViewById(R.id.control_bluetooth_toggle);
        bluetoothStatus = root.findViewById(R.id.control_bluetooth_status);
        mediaTitle = root.findViewById(R.id.control_media_title);
        mediaPlayer = root.findViewById(R.id.control_media_player);
        mediaArtwork = root.findViewById(R.id.control_media_artwork);
        mediaArtwork.setClipToOutline(true); // round the cover to the background's corners
        sessionManager = activity.getSystemService(MediaSessionManager.class);
        mediaListener = MediaListenerService.component(activity);
        playButton = root.findViewById(R.id.control_media_play);
        brightness = root.findViewById(R.id.control_brightness);
        volume = root.findViewById(R.id.control_volume);
        moduleShiftPx = scale.px(MODULE_START_SHIFT);
        accentColor = activity.getColor(R.color.control_accent);

        audio = activity.getSystemService(AudioManager.class);
        wifiManager = (WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        connectivity = activity.getSystemService(ConnectivityManager.class);
        BluetoothManager bluetoothManager = activity.getSystemService(BluetoothManager.class);
        bluetooth = bluetoothManager == null ? null : bluetoothManager.getAdapter();
        resolver = activity.getContentResolver();

        root.setListener(this);
        // Slider icons sit 18 in from the slider's corner and are 24 square (design units).
        brightness.setIcon(activity.getDrawable(R.drawable.ic_control_brightness), scale.px(18), scale.px(24));
        volume.setIcon(activity.getDrawable(R.drawable.ic_control_volume), scale.px(18), scale.px(24));
        brightness.setListener(this);
        volume.setListener(this);

        // Circle toggles; the rest of the module opens the system settings.
        modules[0].setOnClickListener(view -> openWifiSettings());
        modules[1].setOnClickListener(view -> openBluetoothSettings());
        wifiToggle.setOnClickListener(view -> toggleWifi());
        bluetoothToggle.setOnClickListener(view -> toggleBluetooth());
        addPressFeedback(wifiToggle, wifiToggle);
        addPressFeedback(bluetoothToggle, bluetoothToggle);

        bindMediaButton(R.id.control_media_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        bindMediaButton(R.id.control_media_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        bindMediaButton(R.id.control_media_next, KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    /** The control center is only offered on rooted devices (an {@code su} binary exists). */
    static boolean isAvailable() {
        return RootShell.isSuInstalled();
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        if (open) return;
        open = true;
        boolean fromHidden = root.getVisibility() != View.VISIBLE;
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
    void close() {
        if (!open) return;
        open = false;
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
            if (!open) root.setVisibility(View.GONE);
        });
    }

    /** Animates the home-screen blur and the dim layer together, from wherever they are now. */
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

    private void setBackdropProgress(float progress) {
        backdropProgress = progress;
        backdrop.setAlpha(progress);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            float radius = progress * homeBlurPx;
            // A zero-radius blur is invalid, and no effect at all is cheaper anyway.
            homeContent.setRenderEffect(radius < 0.5f ? null
                    : RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
    }

    /** Coming back from a settings screen opened from here: re-read everything. */
    void onResume() {
        if (open) refreshAll();
    }

    @Override public void onDismissRequested() {
        close();
    }

    // ---- Sliders ----

    @Override public boolean onStartTracking(ControlSliderView slider) {
        if (slider == brightness && !Settings.System.canWrite(activity)) {
            // Grant the app-op through root; writes start working mid-drag once it lands.
            RootShell.run("appops set " + activity.getPackageName() + " WRITE_SETTINGS allow",
                    (success, output) -> {
                        if (!Settings.System.canWrite(activity)) requestWriteSettings();
                    });
        }
        return true;
    }

    private void requestWriteSettings() {
        Toast.makeText(activity, R.string.control_brightness_permission, Toast.LENGTH_LONG).show();
        startSafely(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:" + activity.getPackageName())));
    }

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

    @Override public void onStopTracking(ControlSliderView slider) {
        if (slider == brightness) refreshBrightness(); else refreshVolume();
    }

    // ---- State ----

    private void refreshAll() {
        refreshWifi();
        refreshBluetooth();
        refreshMedia();
        refreshBrightness();
        refreshVolume();
    }

    private void refreshWifi() {
        boolean actual = isWifiOn();
        if (pendingWifi != null && pendingWifi == actual) pendingWifi = null;
        boolean on = pendingWifi != null ? pendingWifi : actual;
        Network network = on ? activeWifiNetwork() : null;
        setToggle(wifiToggle, on);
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

    private Network activeWifiNetwork() {
        if (connectivity == null) return null;
        Network active = connectivity.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : connectivity.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? active : null;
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

    private void refreshBluetooth() {
        boolean actual = isBluetoothOn();
        if (pendingBluetooth != null && pendingBluetooth == actual) pendingBluetooth = null;
        boolean enabled = pendingBluetooth != null ? pendingBluetooth : actual;
        setToggle(bluetoothToggle, enabled);
        bluetoothToggle.setImageResource(enabled ? R.drawable.ic_bluetooth_on : R.drawable.ic_bluetooth_off);
        bluetoothStatus.setText(enabled ? R.string.control_on : R.string.control_off);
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

    private void refreshMedia() {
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

    private static boolean isPlaying(MediaController controller) {
        PlaybackState state = controller.getPlaybackState();
        if (state == null) return false;
        int code = state.getState();
        return code == PlaybackState.STATE_PLAYING || code == PlaybackState.STATE_BUFFERING
                || code == PlaybackState.STATE_CONNECTING;
    }

    private static String metadataText(MediaMetadata metadata, String... keys) {
        if (metadata == null) return null;
        for (String key : keys) {
            CharSequence value = metadata.getText(key);
            if (value != null && value.length() > 0) return value.toString();
        }
        return null;
    }

    /** Song cover / video thumbnail: art, then album art, then the session's display icon. */
    private static Bitmap metadataBitmap(MediaMetadata metadata) {
        if (metadata == null) return null;
        for (String key : new String[] { MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON }) {
            Bitmap bitmap = metadata.getBitmap(key);
            if (bitmap != null) return bitmap;
        }
        return null;
    }

    private String appLabel(String packageName) {
        PackageManager pm = activity.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }

    // ---- Media sessions ----

    private boolean hasListenerAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            NotificationManager notifications = activity.getSystemService(NotificationManager.class);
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

    private void untrackSessions() {
        if (sessionsTracked) {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            sessionsTracked = false;
        }
        setMediaController(null);
    }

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

    private void refreshBrightness() {
        int level = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, MAX_BRIGHTNESS / 2);
        brightness.setValue((float) Math.sqrt(Math.max(0, level) / (float) MAX_BRIGHTNESS));
    }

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

    private void registerUpdates() {
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION);
            filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            filter.addAction(VOLUME_CHANGED_ACTION);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                activity.registerReceiver(stateReceiver, filter);
            }
            receiverRegistered = true;
        }
        resolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessObserver);

        if (connectivity != null && networkCallback == null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    mainHandler.post(ControlCenterController.this::refreshWifi);
                }

                @Override public void onLost(Network network) {
                    mainHandler.post(ControlCenterController.this::refreshWifi);
                }

                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    mainHandler.post(ControlCenterController.this::refreshWifi);
                }
            };
            try {
                connectivity.registerDefaultNetworkCallback(networkCallback);
            } catch (RuntimeException e) {
                networkCallback = null;
            }
        }

        trackSessions();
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

    private void unregisterUpdates() {
        if (receiverRegistered) {
            activity.unregisterReceiver(stateReceiver);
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
        mainHandler.removeCallbacksAndMessages(null);
    }

    // ---- Actions ----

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

    private void openBluetoothSettings() {
        startSafely(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
    }

    private void openWifiSettings() {
        Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? new Intent(Settings.Panel.ACTION_WIFI)
                : new Intent(Settings.ACTION_WIFI_SETTINGS);
        startSafely(intent);
    }

    private void bindMediaButton(int viewId, int keyCode) {
        View button = root.findViewById(viewId);
        button.setOnClickListener(view -> {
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
        });
        addPressFeedback(button, button);
    }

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

    private void startSafely(Intent intent) {
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException ignored) { }
    }

    private void registerBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null) return;
        OnBackInvokedCallback callback = this::close;
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        backCallback = callback;
    }

    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback == null) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                (OnBackInvokedCallback) backCallback);
        backCallback = null;
    }
}
