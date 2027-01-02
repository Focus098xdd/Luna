package io.github.focus098xdd.luna.overlay;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.luna.feature.apple.AirPods;
import com.example.luna.feature.apple.AirPodsStatus;

import io.github.focus098xdd.luna.MediaListenerService;
import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.controlcenter.ControlCenterController;
import io.github.focus098xdd.luna.ui.DesignScale;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * iOS-style Dynamic Island: a black horizontal pill at the top centre, over every app. On a phone
 * held sideways it is hidden, and only comes out of the top left corner when someone calls.
 * {@link AssistiveTouchService} shows it in its own accessibility overlay window. It morphs
 * (size and corner radius spring together) between:
 * <ul>
 *   <li>idle: a small pill;</li>
 *   <li>now playing: cover art on the left, bouncing bars on the right; a tap expands it into
 *       a card with title, app and previous / play-pause / next; a tap on the card opens the
 *       player, a tap anywhere else collapses it;</li>
 *   <li>charging: briefly "Charging" and the battery level in green when a charger is
 *       plugged in; the same for AirPods and their battery when they connect, and "Low Battery"
 *       in red when the battery falls to 20 and to 10 %;</li>
 *   <li>notifications: briefly the app icon, title and text of a new notification (tap to
 *       open it). Skipped while the device is locked, for silent / ongoing / filtered ones;</li>
 *   <li>a call: who is calling, for as long as it rings, with buttons to decline and answer it
 *       (tap to open the call). Once it is answered: "Call" and how long it has lasted, until it
 *       ends. All of it comes from the phone app's notification.</li>
 * </ul>
 * Now playing follows every kind of playback it can see: all active media sessions (each one
 * is watched, so whichever starts playing takes over), sessions that only show up through a
 * media notification, and, as a last resort, plain audio from an app with no session at all
 * (a game, an in-app video), shown without a cover and controlled with media keys.
 * Each kind can be switched off in Luna Settings → Dynamic Island ({@link #PREFS}). Now
 * playing and notifications need {@link MediaListenerService}'s notification access. The
 * window is exactly the pill's size, so it never blocks touches on the app around it.
 */
public final class DynamicIsland implements MediaListenerService.Listener {
    static final String PREFS = "dynamic_island";
    static final String KEY_ENABLED = "enabled";
    public static final String KEY_MEDIA = "media";
    public static final String KEY_CHARGING = "charging";
    public static final String KEY_AIRPODS = "airpods";
    public static final String KEY_NOTIFICATIONS = "notifications";
    public static final String KEY_CALLS = "calls";
    /** The pill's size in percent, and how far it is moved right and down from its usual place, in dp. */
    public static final String KEY_SIZE = "size";
    public static final String KEY_X = "x";
    public static final String KEY_Y = "y";

    private static final int IDLE = 0;
    private static final int MEDIA = 1;
    private static final int MEDIA_EXPANDED = 2;
    private static final int CHARGING = 3;
    private static final int NOTIFICATION = 4;
    private static final int CALL = 5;
    private static final int ONGOING_CALL = 6;

    /** A pill with one line, and how far its text stays from its ends, in dp. */
    private static final float COMPACT_DP = 24f;
    private static final float COMPACT_SIDE_DP = 10f;
    /** Pill sizes per state, in dp: {width, height}. */
    private static final float[][] SIZE = {
            { 110, COMPACT_DP }, { 256, COMPACT_DP }, { 320, 124 }, { 256, COMPACT_DP }, { 320, 48 }, { 320, 48 },
            { 256, COMPACT_DP },
    };
    private static final float TOP_DP = 6f;
    private static final float MAX_RADIUS_DP = 32f;
    /** In what is taller than one line, the text keeps this far below the middle of a camera. */
    private static final float CAMERA_DP = 4f;
    private static final float TEXT_DP = 12f;
    /** The user's text size counts up to here; beyond it the text wouldn't fit in the pill. */
    private static final float MAX_FONT_SCALE = 1.3f;
    private static final long MORPH_MS = 420;
    private static final long CHARGING_MS = 3000;
    private static final long NOTIFICATION_MS = 4500;
    private static final long EXPANDED_IDLE_MS = 8000;
    /** Session-less audio must last this long before it counts as playing (skips taps and blips). */
    private static final long AUDIO_SETTLE_MS = 1500;
    private static final int LEVEL_GREEN = 0xFF2CEF49;
    private static final int LEVEL_RED = 0xFFEF2C2C;
    private static final int ANSWER_GREEN = 0xFF00A72C;
    private static final int DECLINE_RED = 0xFFCA2D2D;
    private static final int SECONDARY_TEXT = 0xFFA7A7A7;

    private final Context context;
    private final WindowManager windowManager;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MediaSessionManager sessionManager;
    private final AudioManager audio;
    private final ComponentName listenerComponent;

    /** Turning a phone from one side to the other moves the camera without a configuration change. */
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { }

        @Override public void onDisplayRemoved(int displayId) { }

        @Override public void onDisplayChanged(int displayId) {
            if (!isSideways() || shownState != CALL || params.x == besideCamera()) return;
            placeWindow();
            windowManager.updateViewLayout(windowRoot, params);
        }
    };

    private FrameLayout pill;
    private FrameLayout windowRoot;
    private GradientDrawable pillBackground;
    private WindowManager.LayoutParams params;
    private final View[] contents = new View[SIZE.length];
    private ValueAnimator morph;
    private int shownState = -1;

    // Now playing
    private ImageView compactArt;
    private IslandBarsView compactBars;
    private ImageView expandedArt;
    private TextView expandedTitle;
    private TextView expandedSubtitle;
    private IslandBarsView expandedBars;
    private ImageView playButton;
    // Charging
    private TextView chargingLabel;
    private TextView chargingLevel;
    // Notification
    private ImageView notificationIcon;
    private TextView notificationTitle;
    private TextView notificationText;
    private PendingIntent notificationIntent;
    // Call
    private ImageView callPicture;
    private TextView callName;
    private TextView callText;
    private View declineButton;
    private View answerButton;
    /** The notification of the call that rings, and of the one that was dealt with here but may ring on. */
    private String callKey;
    private String callDone;
    private PendingIntent callIntent;
    private PendingIntent declineIntent;
    private PendingIntent answerIntent;
    // Ongoing call
    private Chronometer ongoingTime;
    /** The notification of the call that was answered, or null. */
    private String ongoingKey;
    private PendingIntent ongoingIntent;
    /** The battery's last known level in percent, or -1. */
    private int batteryLevel = -1;

    private boolean started;
    private boolean expanded;
    /** The connected AirPods were announced already. */
    /** The AirPods whose connection was announced, or null; and whether their battery was too. */
    private String airPodsConnected;
    private boolean airPodsShown;
    private final Runnable airPodsListener = this::onAirPods;
    /** A short-lived CHARGING / NOTIFICATION state over the base state, or -1. */
    private int alert = -1;
    private boolean sessionsTracked;
    private boolean accessRequested;
    private MediaController mediaController;
    /** Every session being watched for playback: the active ones and those from media notifications. */
    private final List<MediaController> watched = new ArrayList<>();
    /** The active sessions as the system last reported them. */
    private List<MediaController> activeSessions = new ArrayList<>();
    /** Audio is playing but no session says so (an app without a media session). */
    private boolean audioOnly;
    private Object playbackCallback;
    private final Runnable checkAudio = this::checkAudio;
    private final Runnable forgetCall = () -> callDone = null;
    private final Set<String> alertedKeys = new HashSet<>();

    private final Runnable clearAlert = () -> {
        alert = -1;
        notificationIntent = null;
        update();
    };
    private final Runnable collapse = () -> {
        expanded = false;
        update();
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = this::onActiveSessions;
    /** Registered on every watched session: any of them may start or stop playing. */
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            chooseSession();
            scheduleAudioCheck();
        }

        @Override public void onMetadataChanged(MediaMetadata metadata) {
            bindMedia();
        }

        @Override public void onSessionDestroyed() {
            reloadSessions();
        }
    };

    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context receiverContext, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                onBattery(intent);
            } else if (prefs.getBoolean(KEY_CHARGING, true)) {
                showCharging();
            }
        }
    };

    /** The island's window is added to windowManager when it starts. */
    public DynamicIsland(Context context, WindowManager windowManager) {
        this.context = context;
        this.windowManager = windowManager;
        prefs = prefs(context);
        sessionManager = context.getSystemService(MediaSessionManager.class);
        audio = context.getSystemService(AudioManager.class);
        listenerComponent = MediaListenerService.component(context);
    }

    // ---- Preferences (Luna Settings) ----

    /** The "dynamic_island" preferences. */
    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The main Dynamic Island switch (off by default). */
    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    /** Saves the main Dynamic Island switch. */
    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** Whether one kind of content (KEY_MEDIA, KEY_CHARGING, KEY_AIRPODS, KEY_NOTIFICATIONS, KEY_CALLS) is shown. */
    public static boolean shows(Context context, String key) {
        return prefs(context).getBoolean(key, true);
    }

    /** Saves whether one kind of content is shown. */
    public static void setShows(Context context, String key, boolean shown) {
        prefs(context).edit().putBoolean(key, shown).apply();
    }

    /** Whether a preference only changes the pill's size or place: then {@link #layout()} is enough. */
    public static boolean isPlacement(String key) {
        return KEY_SIZE.equals(key) || KEY_X.equals(key) || KEY_Y.equals(key);
    }

    /** The largest useful {@link #KEY_X}: there the empty pill touches the margin. */
    public static int maxX(Context context) {
        return Math.round(context.getResources().getConfiguration().screenWidthDp / 2f - SIZE[IDLE][0] / 2 - TOP_DP);
    }

    /** Starts, stops or re-reads what to show after a settings change. */
    public void applyPrefs() {
        if (!prefs.getBoolean(KEY_ENABLED, false)) {
            stop();
            return;
        }
        start();
        if (prefs.getBoolean(KEY_MEDIA, true)) trackSessions(); else untrackSessions();
        if ((prefs.getBoolean(KEY_MEDIA, true) || prefs.getBoolean(KEY_NOTIFICATIONS, true) || prefs.getBoolean(KEY_CALLS, true))
                && !MediaListenerService.hasAccess(context) && !accessRequested) {
            accessRequested = true; // once per run; Luna Settings offers it again
            MediaListenerService.requestAccessQuietly(context);
        }
        if (prefs.getBoolean(KEY_CALLS, true)) MediaListenerService.showCallers(context);
        update();
    }

    // ---- Lifecycle ----

    /** Creates the pill window and starts listening to charging, sessions and notifications. */
    private void start() {
        if (started) return;
        started = true;
        buildViews();
        int[] size = sizePx(IDLE);
        params = new WindowManager.LayoutParams(size[0], size[1],
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        windowRoot = new FrameLayout(context);
        windowRoot.setClipChildren(false);
        windowRoot.setLayoutParams(new ViewGroup.LayoutParams(params.width, params.height));
        windowRoot.addView(pill, new FrameLayout.LayoutParams(size[0], size[1], Gravity.CENTER));
        placeWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.setFitInsetsTypes(0);
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        applySize(size[0], size[1]);
        windowManager.addView(windowRoot, params);
        shownState = IDLE;
        contents[IDLE].setVisibility(View.VISIBLE);

        batteryLevel = -1;
        IntentFilter power = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        power.addAction(Intent.ACTION_BATTERY_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(powerReceiver, power, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(powerReceiver, power);
        }
        MediaListenerService.addListener(this);
        context.getSystemService(DisplayManager.class).registerDisplayListener(displayListener, handler);
        airPodsConnected = AirPods.getAddress();
        airPodsShown = AirPods.getStatus() != null;
        AirPods.addListener(airPodsListener);
    }

    /** Removes the pill window and stops every listener. */
    public void stop() {
        if (!started) return;
        started = false;
        MediaListenerService.removeListener(this);
        AirPods.removeListener(airPodsListener);
        context.unregisterReceiver(powerReceiver);
        context.getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener);
        untrackSessions();
        handler.removeCallbacksAndMessages(null);
        if (morph != null) morph.cancel();
        if (windowRoot != null && windowRoot.isAttachedToWindow()) windowManager.removeViewImmediate(windowRoot);
        pill = null;
        windowRoot = null;
        alert = -1;
        expanded = false;
        shownState = -1;
        alertedKeys.clear();
        callKey = null;
        callDone = null;
        ongoingKey = null;
    }

    /** Hidden while a screenshot is taken, like the AssistiveTouch button. */
    public void setHidden(boolean hidden) {
        if (pill != null) pill.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
    }

    // ---- State ----

    /** True if the followed session is playing, or audio plays without any session. */
    private boolean isPlaying() {
        return audioOnly || (mediaController != null && ControlCenterController.isPlaying(mediaController));
    }

    /** What the pill should show now: a call that rings, an alert, a call under way, the player or idle. */
    private int targetState() {
        if (callKey != null) return CALL;
        if (alert >= 0) return alert;
        if (ongoingKey != null && prefs.getBoolean(KEY_CALLS, true)) return ONGOING_CALL;
        boolean media = prefs.getBoolean(KEY_MEDIA, true) && (mediaController != null || audioOnly);
        if (expanded && media) return MEDIA_EXPANDED;
        if (media && isPlaying()) return MEDIA;
        return IDLE;
    }

    /** Updates the bars and play button, and morphs to the target state if it changed. */
    private void update() {
        if (!started) return;
        int target = targetState();
        if (target != MEDIA_EXPANDED) {
            expanded = false;
            handler.removeCallbacks(collapse);
        }
        boolean playing = isPlaying();
        compactBars.setPlaying(playing);
        expandedBars.setPlaying(playing);
        playButton.setImageResource(playing ? R.drawable.ic_track_pause : R.drawable.ic_track_play);
        if (target != shownState) morphTo(target);
    }

    /** Springs the pill to the new state's size while the old content fades out and the new one in. */
    private void morphTo(int state) {
        View old = shownState >= 0 ? contents[shownState] : null;
        View next = contents[state];
        shownState = state;
        if (old != null && old != next) {
            old.animate().cancel();
            old.animate().alpha(0f).setStartDelay(0).setDuration(90)
                    .withEndAction(() -> {
                        if (contents[shownState] != old) old.setVisibility(View.GONE);
                    }).start();
        }
        next.animate().cancel();
        next.setVisibility(View.VISIBLE);
        next.setAlpha(0f);
        next.animate().alpha(1f).setStartDelay(MORPH_MS / 3).setDuration(200).start();

        if (morph != null) morph.cancel();
        boolean sideways = isSideways();
        if (sideways && state == CALL) { // out of nothing, not out of what was hidden
            int[] idle = sizePx(IDLE);
            applySize(idle[0], idle[1]);
            placeWindow();
        } else if (sideways) {
            pill.animate().alpha(0f).setDuration(MORPH_MS / 2).start();
        }
        ViewGroup.LayoutParams current = pill.getLayoutParams();
        int fromWidth = current.width;
        int fromHeight = current.height;
        int[] to = sizePx(state);
        morph = ValueAnimator.ofFloat(0f, 1f);
        morph.setDuration(MORPH_MS);
        morph.setInterpolator(new OvershootInterpolator(1.0f));
        morph.addUpdateListener(animation -> {
            if (pill == null || !pill.isAttachedToWindow()) return;
            float f = (float) animation.getAnimatedValue();
            applySize(Math.round(fromWidth + (to[0] - fromWidth) * f),
                    Math.round(fromHeight + (to[1] - fromHeight) * f));
            windowManager.updateViewLayout(windowRoot, params);
        });
        morph.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                pill.animate().cancel();
                pill.setAlpha(1f);
                placeWindow(); // on a phone held sideways it goes away after a call
            }
        });
        morph.start();
    }

    /**
     * Sets the window size and the matching corner radius. The pill is laid out at its normal size and
     * drawn at the chosen one; the window is as large as what is drawn.
     */
    private void applySize(int width, int height) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        FrameLayout.LayoutParams contentParams = (FrameLayout.LayoutParams) pill.getLayoutParams();
        contentParams.width = width;
        contentParams.height = height;
        pill.setLayoutParams(contentParams);
        float scale = scale();
        pill.setScaleX(scale);
        pill.setScaleY(scale);
        params.width = Math.round(width * scale);
        params.height = Math.round(height * scale);
        params.x = xPx();
        windowRoot.getLayoutParams().width = params.width;
        windowRoot.getLayoutParams().height = params.height;
        pillBackground.setCornerRadius(Math.min(height / 2f, dp(MAX_RADIUS_DP)));
    }

    /** Top centre, or where the user moved it. A phone held sideways has no room for it there: only a call shows, at the top left. */
    private void placeWindow() {
        boolean sideways = isSideways();
        params.gravity = Gravity.TOP | (sideways ? Gravity.LEFT : Gravity.CENTER_HORIZONTAL);
        params.x = xPx();
        clearCamera();
        params.y = topPx();
        windowRoot.setVisibility(sideways && shownState != CALL ? View.GONE : View.VISIBLE);
    }

    /** How far down the middle of a camera in the middle of the top edge is, or -1 without one. */
    private int cameraY() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || isSideways()) return -1;
        DisplayCutout cutout = windowManager.getDefaultDisplay().getCutout();
        Rect camera = cutout == null ? new Rect() : cutout.getBoundingRectTop();
        int middle = context.getResources().getDisplayMetrics().widthPixels / 2;
        if (camera.left >= middle || camera.right <= middle) return -1;
        return camera.bottom - Math.min(camera.width(), camera.height()) / 2; // its rectangle reaches up to the edge
    }

    /** Every state's pill starts at the same height, around the camera if there is one. */
    private int topPx() {
        int camera = cameraY();
        int top = camera < 0 ? dp(TOP_DP) : camera - Math.round(dp(COMPACT_DP / 2) * scale());
        return Math.max(0, top + (isSideways() ? 0 : dp(prefs.getInt(KEY_Y, 0))));
    }

    /** From the middle of the screen; for a phone held sideways, from its left edge. */
    private int xPx() {
        if (isSideways()) return besideCamera();
        return keepOnScreen(dp(prefs.getInt(KEY_X, 0)), params.width,
                context.getResources().getDisplayMetrics().widthPixels, dp(TOP_DP));
    }

    /** How far from the middle a pill of this width can be, if it is to be that far. */
    static int keepOnScreen(int x, int width, int screen, int margin) {
        int most = Math.max(0, (screen - width) / 2 - margin);
        return Math.max(-most, Math.min(most, x));
    }

    private float scale() {
        return prefs.getInt(KEY_SIZE, 100) / 100f;
    }

    /** The room above the text of the taller states that keeps it below the camera, before scaling. */
    private int cameraRoom() {
        int camera = cameraY();
        return camera < 0 ? 0 : cameraRoom(camera + dp(CAMERA_DP), topPx(), dp(SIZE[NOTIFICATION][1] / 2), scale());
    }

    /**
     * @param textTop where the text may start on the screen
     * @param toMiddle from there to the middle of two lines: a small pill's come no closer to the camera than usual
     */
    static int cameraRoom(int textTop, int pillTop, int toMiddle, float scale) {
        return Math.max(0, Math.round((textTop - pillTop) / scale + Math.max(0, toMiddle / scale - toMiddle)));
    }

    /** Keeps the text of the taller states below the camera. */
    private void clearCamera() {
        int top = cameraRoom();
        int side = top / 2; // the pill is rounder, too
        contents[NOTIFICATION].setPaddingRelative(dp(6) + side, 0, dp(6) + side, 0);
        contents[CALL].setPaddingRelative(dp(6) + side, 0, dp(4) + side, 0);
        for (TextView title : new TextView[] { notificationTitle, callName }) {
            ((View) title.getParent()).setPadding(dp(10), top, dp(10), 0);
        }
        contents[MEDIA_EXPANDED].setPadding(dp(12), dp(12) + top, dp(12), dp(6));
    }

    private boolean isSideways() {
        return DesignScale.isPhoneScreen(context) && context.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** From the left edge, past the camera if it is on that side. */
    private int besideCamera() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return dp(2 * TOP_DP);
        DisplayCutout cutout = windowManager.getDefaultDisplay().getCutout();
        return dp(2 * TOP_DP) + (cutout == null ? 0 : cutout.getSafeInsetLeft());
    }

    /** Repositions and resizes the island after the display rotates or the user moved or resized it. */
    public void layout() {
        if (!started || pill == null || windowRoot == null) return;
        if (morph != null) morph.cancel();
        int[] size = sizePx(Math.max(0, shownState));
        placeWindow();
        applySize(size[0], size[1]);
        windowManager.updateViewLayout(windowRoot, params);
    }

    /** Width and height of a state in pixels, before scaling; never wider than the screen after it. */
    private int[] sizePx(int state) {
        int widest = context.getResources().getDisplayMetrics().widthPixels - 2 * dp(TOP_DP);
        return new int[] { Math.min(dp(SIZE[state][0]), (int) (widest / scale())),
                dp(SIZE[state][1]) + (SIZE[state][1] > COMPACT_DP ? cameraRoom() : 0) };
    }

    // ---- Taps ----

    /** Tap: expands the player, opens the player or notification, or dismisses an alert. */
    private void onPillClicked() {
        switch (shownState) {
            case MEDIA:
                expanded = true;
                scheduleCollapse();
                update();
                break;
            case MEDIA_EXPANDED:
                openPlayer();
                collapse.run();
                break;
            case NOTIFICATION:
                PendingIntent intent = notificationIntent;
                handler.removeCallbacks(clearAlert);
                clearAlert.run();
                if (intent != null) sendPendingIntent(intent);
                break;
            case CHARGING:
                handler.removeCallbacks(clearAlert);
                clearAlert.run();
                break;
            case CALL:
                finishCall(callIntent);
                break;
            case ONGOING_CALL:
                if (ongoingIntent != null) sendPendingIntent(ongoingIntent);
                break;
            default:
                break;
        }
    }

    /** Collapses the expanded player after a while without touches. */
    private void scheduleCollapse() {
        handler.removeCallbacks(collapse);
        handler.postDelayed(collapse, EXPANDED_IDLE_MS);
    }

    /** Opens the player's screen (session activity, else its launcher). */
    private void openPlayer() {
        MediaController controller = mediaController;
        if (controller == null) return;
        PendingIntent session = controller.getSessionActivity();
        if (session != null && sendPendingIntent(session)) return;
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(controller.getPackageName());
        if (launch == null) return;
        try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
    }

    /** Sends an app's PendingIntent from the service; false if it failed. */
    private boolean sendPendingIntent(PendingIntent intent) {
        return MediaListenerService.send(context, intent);
    }

    // ---- Charging ----

    /** Shows "Charging" with the battery level for a few seconds. */
    private void showCharging() {
        showLevel(R.string.island_charging, percent(context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED))),
                LEVEL_GREEN);
    }

    /** Tells once when the battery falls to 20 and to 10 %, unless it is being charged. */
    private void onBattery(Intent battery) {
        int before = batteryLevel;
        batteryLevel = percent(battery);
        if (battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0 && isLow(before, batteryLevel)
                && prefs.getBoolean(KEY_CHARGING, true)) {
            showLevel(R.string.island_low_battery, batteryLevel, LEVEL_RED);
        }
    }

    /** Whether the battery has just fallen to 20 or to 10 %; levels are in percent, or -1. */
    static boolean isLow(int before, int now) {
        return now >= 0 && ((before > 20 && now <= 20) || (before > 10 && now <= 10));
    }

    /** The level in an ACTION_BATTERY_CHANGED, in percent, or -1. */
    private static int percent(Intent battery) {
        int level = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery == null ? 100 : battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        return level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
    }

    /** Shows a label and a level in percent (none if it is below 0) for a few seconds. */
    private void showLevel(int label, int percent, int color) {
        chargingLabel.setText(label);
        chargingLevel.setText(percent < 0 ? "" : context.getString(R.string.island_percent, percent));
        chargingLevel.setTextColor(color);
        showAlert(CHARGING, CHARGING_MS);
    }

    /**
     * Shows the AirPods for a few seconds, once when they connect and once when their battery (the
     * emptier pod) is known: some never tell Android their battery.
     */
    private void onAirPods() {
        String address = AirPods.getAddress();
        AirPodsStatus status = AirPods.getStatus();
        Integer level = status == null ? null : status.getLowest();
        boolean connected = address != null && !address.equals(airPodsConnected);
        airPodsConnected = address;
        if (status == null) airPodsShown = false;
        if (!connected && (airPodsShown || level == null)) return;
        airPodsShown = level != null;
        if (!prefs.getBoolean(KEY_AIRPODS, true)) return;
        chargingLabel.setText(R.string.airpods);
        chargingLevel.setText(level == null ? context.getString(R.string.selector_connected)
                : context.getString(R.string.island_percent, level));
        chargingLevel.setTextColor(LEVEL_GREEN);
        showAlert(CHARGING, CHARGING_MS);
    }

    /** Shows a short-lived state (charging or notification) for durationMs. */
    private void showAlert(int state, long durationMs) {
        alert = state;
        handler.removeCallbacks(clearAlert);
        handler.postDelayed(clearAlert, durationMs);
        if (shownState == state) {
            // Already showing this kind: refresh the content with a little bounce.
            contents[state].setAlpha(0.4f);
            contents[state].animate().alpha(1f).setStartDelay(0).setDuration(200).start();
        }
        update();
    }

    // ---- Notifications ----

    /** Notification access became available: start following media sessions. */
    @Override public void onListenerConnected() {
        // Did they stop while nobody told?
        if (callKey != null && !isPosted(callKey)) endCall(callKey);
        if (ongoingKey != null && !isPosted(ongoingKey)) endOngoing(ongoingKey);
        if (started && prefs.getBoolean(KEY_MEDIA, true)) trackSessions();
    }

    private static boolean isPosted(String key) {
        return Arrays.stream(MediaListenerService.active()).anyMatch(each -> each.getKey().equals(key));
    }

    /** A removed media notification may take its session with it. */
    @Override public void onNotificationRemoved(StatusBarNotification removed) {
        if (sessionsTracked && sessionToken(removed) != null) rewatch();
        endCall(removed.getKey());
        endOngoing(removed.getKey());
    }

    /** Shows a new notification's icon, title and text if it should alert. */
    @Override public void onNotificationPosted(StatusBarNotification posted,
                                               NotificationListenerService.RankingMap ranking) {
        if (sessionsTracked && sessionToken(posted) != null) rewatch(); // a player's media notification
        if (!started || showCall(posted, ranking)) return;
        if (!prefs.getBoolean(KEY_NOTIFICATIONS, true) || !shouldShow(posted, ranking)) return;
        Notification notification = posted.getNotification();
        Bundle extras = notification.extras;
        CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = extras.getCharSequence(Notification.EXTRA_TEXT);
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;
        PackageManager pm = context.getPackageManager();
        Drawable icon;
        try {
            icon = pm.getApplicationIcon(posted.getPackageName());
        } catch (PackageManager.NameNotFoundException e) {
            icon = null;
        }
        notificationIcon.setImageDrawable(icon);
        notificationTitle.setText(TextUtils.isEmpty(title) ? appLabel(posted.getPackageName()) : title);
        notificationText.setText(text);
        notificationText.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        notificationIntent = notification.contentIntent;
        showAlert(NOTIFICATION, NOTIFICATION_MS);
    }

    /** Only new, alerting notifications from other apps, and never on the lock screen. */
    private boolean shouldShow(StatusBarNotification posted, NotificationListenerService.RankingMap ranking) {
        Notification notification = posted.getNotification();
        if (posted.isOngoing() || context.getPackageName().equals(posted.getPackageName())) return false;
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;
        if (Notification.CATEGORY_TRANSPORT.equals(notification.category)) return false; // media
        boolean seen = !alertedKeys.add(posted.getKey());
        if (seen && (notification.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) return false;
        if (alertedKeys.size() > 200) alertedKeys.clear();
        return mayAlert(posted, ranking);
    }

    /** Neither silent, nor kept back by Do Not Disturb, nor on the lock screen. */
    private boolean mayAlert(StatusBarNotification posted, NotificationListenerService.RankingMap ranking) {
        if (ranking != null) {
            NotificationListenerService.Ranking rank = new NotificationListenerService.Ranking();
            if (ranking.getRanking(posted.getKey(), rank)) {
                if (!rank.matchesInterruptionFilter()) return false; // Do Not Disturb
                if (rank.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) return false; // silent
            }
        }
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard == null || !keyguard.isKeyguardLocked();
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

    // ---- Calls ----

    /**
     * Whether a notification with this category and Notification.EXTRA_CALL_TYPE is about a call that rings now.
     * While the phone app shows the call itself, it neither takes the screen nor pops up.
     */
    static boolean isRinging(String category, int callType, boolean takesScreen, boolean popsUp) {
        if (callType != Notification.CallStyle.CALL_TYPE_UNKNOWN) {
            return callType == Notification.CallStyle.CALL_TYPE_INCOMING && (takesScreen || popsUp);
        }
        return Notification.CATEGORY_CALL.equals(category) && takesScreen; // an older app: only one that rings wants the screen
    }

    /** Whether it is about a call under way; an older app's only counts once it counts the time. */
    static boolean isOngoing(String category, int callType, boolean counting) {
        return callType == Notification.CallStyle.CALL_TYPE_ONGOING
                || (callType == Notification.CallStyle.CALL_TYPE_UNKNOWN && Notification.CATEGORY_CALL.equals(category) && counting);
    }

    /** Shows "Call" and its time, if the phone app counts it (not while it still rings at the other end). */
    private void showOngoing(StatusBarNotification posted, boolean counting) {
        Notification notification = posted.getNotification();
        ongoingKey = posted.getKey();
        ongoingIntent = notification.contentIntent;
        ongoingTime.setVisibility(counting ? View.VISIBLE : View.GONE);
        if (counting) {
            ongoingTime.setBase(SystemClock.elapsedRealtime() - (System.currentTimeMillis() - notification.when));
            ongoingTime.start();
        } else {
            ongoingTime.stop();
        }
        update();
    }

    /** This call is over. */
    private void endOngoing(String key) {
        if (!key.equals(ongoingKey)) return;
        ongoingKey = null;
        ongoingTime.stop();
        update();
    }

    /** Shows who is calling until it is answered or stops; false if this notification isn't about that. */
    private boolean showCall(StatusBarNotification posted, NotificationListenerService.RankingMap ranking) {
        Notification notification = posted.getNotification();
        Bundle extras = notification.extras;
        NotificationListenerService.Ranking rank = new NotificationListenerService.Ranking();
        boolean popsUp = ranking != null && ranking.getRanking(posted.getKey(), rank)
                && rank.getImportance() >= NotificationManager.IMPORTANCE_HIGH;
        if (!isRinging(notification.category, extras.getInt(Notification.EXTRA_CALL_TYPE),
                notification.fullScreenIntent != null, popsUp)) {
            endCall(posted.getKey()); // it was answered, or opened in the phone app
            boolean counting = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && notification.when > 0;
            if (isOngoing(notification.category, extras.getInt(Notification.EXTRA_CALL_TYPE), counting)) {
                showOngoing(posted, counting);
            } else {
                endOngoing(posted.getKey());
            }
            return false;
        }
        if (!prefs.getBoolean(KEY_CALLS, true)) return false;
        if (posted.getKey().equals(callDone) || !mayAlert(posted, ranking)) return true;
        CharSequence name = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = extras.getCharSequence(Notification.EXTRA_TEXT);
        Icon picture = notification.getLargeIcon();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Person person = extras.getParcelable(Notification.EXTRA_CALL_PERSON);
            if (person != null && picture == null) picture = person.getIcon();
            if (person != null && TextUtils.isEmpty(name)) name = person.getName();
        }
        Drawable shown = picture == null ? null : picture.loadDrawable(context);
        try {
            if (shown == null) shown = context.getPackageManager().getApplicationIcon(posted.getPackageName());
        } catch (PackageManager.NameNotFoundException ignored) { }
        callPicture.setImageDrawable(shown);
        callName.setText(TextUtils.isEmpty(name) ? appLabel(posted.getPackageName()) : name);
        callIntent = notification.contentIntent != null ? notification.contentIntent : notification.fullScreenIntent;
        declineIntent = extras.getParcelable(Notification.EXTRA_DECLINE_INTENT);
        answerIntent = extras.getParcelable(Notification.EXTRA_ANSWER_INTENT);
        // Android 15+ takes the caller and the actions out when the text could be a login code, which any bare number could,
        // unless MediaListenerService.showCallers could turn that off.
        boolean censored = answerIntent == null && extras.getInt(Notification.EXTRA_CALL_TYPE) == Notification.CallStyle.CALL_TYPE_INCOMING;
        callText.setText(censored || TextUtils.isEmpty(text) ? context.getString(R.string.island_calling) : text);
        // Apps that don't say which action is which only get the tap that opens the call.
        declineButton.setVisibility(declineIntent == null ? View.GONE : View.VISIBLE);
        answerButton.setVisibility(answerIntent == null ? View.GONE : View.VISIBLE);
        callKey = posted.getKey();
        update();
        return true;
    }

    /** The call was dealt with here: goes away, also if the phone app still updates its notification. */
    private void finishCall(PendingIntent intent) {
        handler.removeCallbacks(forgetCall);
        callDone = callKey;
        callKey = null;
        update();
        if (intent != null) sendPendingIntent(intent);
    }

    /** This call doesn't ring any more. */
    private void endCall(String key) {
        if (key.equals(callKey)) {
            callDone = callKey;
            callKey = null;
            update();
        }
        if (!key.equals(callDone)) return;
        // Not at once: a phone app takes its notification away and posts it again when its screen turns.
        handler.removeCallbacks(forgetCall);
        handler.postDelayed(forgetCall, 1000);
    }

    // ---- Media sessions ----

    /** Starts following media sessions and plain audio playback (needs notification access). */
    private void trackSessions() {
        if (sessionManager == null || sessionsTracked || !MediaListenerService.hasAccess(context)) return;
        try {
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, handler);
            sessionsTracked = true;
            reloadSessions();
        } catch (SecurityException ignored) {
            return;
        }
        if (audio != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playbackCallback == null) {
            AudioManager.AudioPlaybackCallback callback = new AudioManager.AudioPlaybackCallback() {
                @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    scheduleAudioCheck();
                }
            };
            audio.registerAudioPlaybackCallback(callback, handler);
            playbackCallback = callback;
        }
        scheduleAudioCheck();
    }

    /** Stops following media sessions and audio playback. */
    private void untrackSessions() {
        if (sessionsTracked) {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            sessionsTracked = false;
        }
        if (playbackCallback != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audio.unregisterAudioPlaybackCallback((AudioManager.AudioPlaybackCallback) playbackCallback);
            playbackCallback = null;
        }
        handler.removeCallbacks(checkAudio);
        audioOnly = false;
        activeSessions = new ArrayList<>();
        for (MediaController controller : watched) controller.unregisterCallback(mediaCallback);
        watched.clear();
        setMediaController(null);
    }

    /** Re-reads the active sessions and picks one to follow. */
    private void reloadSessions() {
        if (!sessionsTracked) return;
        try {
            onActiveSessions(sessionManager.getActiveSessions(listenerComponent));
        } catch (SecurityException e) {
            onActiveSessions(null);
        }
    }

    /** The system's list of active sessions changed. */
    private void onActiveSessions(List<MediaController> controllers) {
        activeSessions = controllers == null ? new ArrayList<>() : new ArrayList<>(controllers);
        rewatch();
    }

    /** The media session a notification belongs to (players attach it to their notification), or null. */
    private static MediaSession.Token sessionToken(StatusBarNotification posted) {
        Bundle extras = posted.getNotification().extras;
        Object token = extras == null ? null : extras.get(Notification.EXTRA_MEDIA_SESSION);
        return token instanceof MediaSession.Token ? (MediaSession.Token) token : null;
    }

    /**
     * Watches every session there is: the active ones plus any that only appear through a
     * media notification. Each gets the callback, so whichever starts playing is noticed.
     */
    private void rewatch() {
        List<MediaController> all = new ArrayList<>(activeSessions);
        for (StatusBarNotification posted : MediaListenerService.active()) {
            MediaSession.Token token = sessionToken(posted);
            if (token == null) continue;
            boolean known = false;
            for (MediaController controller : all) known |= controller.getSessionToken().equals(token);
            if (known) continue;
            try {
                all.add(new MediaController(context, token));
            } catch (RuntimeException ignored) { } // the session just went away
        }
        // Keep the controllers already watched (their callback stays registered).
        List<MediaController> next = new ArrayList<>();
        for (MediaController controller : all) {
            MediaController kept = null;
            for (MediaController old : watched) {
                if (old.getSessionToken().equals(controller.getSessionToken())) kept = old;
            }
            if (kept == null) {
                controller.registerCallback(mediaCallback, handler);
                kept = controller;
            }
            next.add(kept);
        }
        for (MediaController old : watched) {
            if (!next.contains(old)) old.unregisterCallback(mediaCallback);
        }
        watched.clear();
        watched.addAll(next);
        chooseSession();
        scheduleAudioCheck();
    }

    /**
     * Follows the session that is playing: the current one if it still plays, else the first
     * watched one that does; with nothing playing it keeps the current one (paused) while it
     * still exists.
     */
    private void chooseSession() {
        MediaController current = null;
        MediaController playing = null;
        for (MediaController controller : watched) {
            boolean isCurrent = mediaController != null
                    && controller.getSessionToken().equals(mediaController.getSessionToken());
            if (isCurrent) current = controller;
            if (ControlCenterController.isPlaying(controller) && (playing == null || isCurrent)) playing = controller;
        }
        setMediaController(playing != null ? playing : current);
    }

    /** Looks again, once things settle, at whether audio plays without a session. */
    private void scheduleAudioCheck() {
        handler.removeCallbacks(checkAudio);
        handler.postDelayed(checkAudio, AUDIO_SETTLE_MS);
    }

    /** Audio that no watched session accounts for (a game, an in-app video) counts as now playing. */
    private void checkAudio() {
        boolean sessionPlaying = false;
        for (MediaController controller : watched) sessionPlaying |= ControlCenterController.isPlaying(controller);
        boolean now = sessionsTracked && !sessionPlaying && audio != null && audio.isMusicActive();
        if (now == audioOnly) return;
        audioOnly = now;
        bindMedia();
    }

    /** Switches the followed session and refreshes the player views. */
    private void setMediaController(MediaController controller) {
        if (controller == mediaController) {
            update(); // same session: only its playing state may have changed
            return;
        }
        mediaController = controller; // its callback is registered by rewatch()
        bindMedia();
    }

    /**
     * Shows the followed session's cover (its app's icon when it has none), title and artist; for audio without a session, a play glyph and "Playing".
     */
    private void bindMedia() {
        if (!started) return;
        MediaController controller = mediaController;
        if (audioOnly && (controller == null || !ControlCenterController.isPlaying(controller))) controller = null;
        MediaMetadata metadata = controller == null ? null : controller.getMetadata();
        Bitmap art = ControlCenterController.metadataBitmap(metadata);
        if (art != null) {
            compactArt.setImageBitmap(art);
            expandedArt.setImageBitmap(art);
        } else if (controller != null) {
            Drawable icon = null;
            try {
                icon = context.getPackageManager().getApplicationIcon(controller.getPackageName());
            } catch (PackageManager.NameNotFoundException ignored) { }
            compactArt.setImageDrawable(icon);
            expandedArt.setImageDrawable(icon == null || icon.getConstantState() == null ? icon
                    : icon.getConstantState().newDrawable());
        } else {
            compactArt.setImageResource(audioOnly ? R.drawable.ic_track_play : 0);
            expandedArt.setImageResource(audioOnly ? R.drawable.ic_track_play : 0);
        }
        String player = controller == null ? null : appLabel(controller.getPackageName());
        String title = ControlCenterController.metadataText(metadata,
                MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = ControlCenterController.metadataText(metadata,
                MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (controller == null && audioOnly) title = context.getString(R.string.island_playing);
        expandedTitle.setText(title != null ? title : player);
        expandedSubtitle.setText(artist != null ? artist : (title != null ? player : null));
        update();
    }

    /** Previous (-1), play / pause (0) or next (1) on the followed session (a media key without one). */
    private void sendMediaAction(int action) {
        MediaController controller = mediaController;
        if (controller == null || (audioOnly && !ControlCenterController.isPlaying(controller))) {
            if (audio == null) return;
            int key = action < 0 ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    : action > 0 ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            long now = SystemClock.uptimeMillis();
            audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0));
            audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0));
            scheduleCollapse();
            scheduleAudioCheck();
            return;
        }
        MediaController.TransportControls controls = controller.getTransportControls();
        if (action < 0) {
            controls.skipToPrevious();
        } else if (action > 0) {
            controls.skipToNext();
        } else if (isPlaying()) {
            controls.pause();
        } else {
            controls.play();
        }
        scheduleCollapse();
    }

    // ---- Views ----

    /** Creates the pill and the content views of every state. */
    @SuppressLint("ClickableViewAccessibility")
    private void buildViews() {
        pill = new FrameLayout(context);
        pillBackground = new GradientDrawable();
        pillBackground.setColor(Color.BLACK);
        pill.setBackground(pillBackground);
        pill.setClipToOutline(true);
        pill.setContentDescription(context.getString(R.string.dynamic_island));
        pill.setOnClickListener(view -> onPillClicked());
        pill.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE && expanded) {
                handler.removeCallbacks(collapse);
                collapse.run();
            }
            return false;
        });

        contents[IDLE] = new View(context);

        // Now playing, compact: cover on the left, bars on the right.
        FrameLayout compact = new FrameLayout(context);
        compactArt = artView(9);
        compact.addView(compactArt, frame(dp(18), dp(18), Gravity.START | Gravity.CENTER_VERTICAL, dp(3), 0));
        compactBars = new IslandBarsView(context);
        compact.addView(compactBars, frame(dp(22), dp(10), Gravity.END | Gravity.CENTER_VERTICAL, 0, dp(COMPACT_SIDE_DP)));
        contents[MEDIA] = compact;

        // Now playing, expanded: cover, title, app / artist, bars; then the transport buttons.
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        expandedArt = artView(10);
        top.addView(expandedArt, new LinearLayout.LayoutParams(dp(48), dp(48)));
        expandedTitle = text(new TextView(context), Color.WHITE, false);
        expandedSubtitle = text(new TextView(context), SECONDARY_TEXT, false);
        top.addView(lines(expandedTitle, expandedSubtitle), rest());
        expandedBars = new IslandBarsView(context);
        top.addView(expandedBars, new LinearLayout.LayoutParams(dp(22), dp(10)));
        card.addView(top);
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.addView(mediaButton(R.drawable.ic_track_previous, -1));
        playButton = mediaButton(R.drawable.ic_track_play, 0);
        controls.addView(playButton);
        controls.addView(mediaButton(R.drawable.ic_track_next, 1));
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        card.addView(controls, controlsParams);
        contents[MEDIA_EXPANDED] = card;

        // Charging, low battery: what it is on the left, the level in green or red on the right.
        chargingLabel = text(new TextView(context), Color.WHITE, false);
        chargingLevel = text(new TextView(context), LEVEL_GREEN, true);
        contents[CHARGING] = ends(chargingLabel, chargingLevel);

        // Notification: app icon, title and text.
        notificationIcon = artView(18);
        notificationTitle = text(new TextView(context), Color.WHITE, false);
        notificationText = text(new TextView(context), SECONDARY_TEXT, false);
        LinearLayout notice = pictured(notificationIcon, lines(notificationTitle, notificationText));
        contents[NOTIFICATION] = notice;

        // Call: picture, the name over the number or "Incoming call", then decline and answer.
        callPicture = artView(18);
        callName = text(new TextView(context), Color.WHITE, false);
        callText = text(new TextView(context), SECONDARY_TEXT, false);
        LinearLayout call = pictured(callPicture, lines(callName, callText));
        declineButton = callButton(DECLINE_RED, R.string.island_decline, 135, () -> finishCall(declineIntent));
        call.addView(declineButton);
        answerButton = callButton(ANSWER_GREEN, R.string.island_answer, 0, () -> finishCall(answerIntent));
        call.addView(answerButton);
        contents[CALL] = call;

        // Ongoing call: "Call" on the left, how long it has lasted on the right.
        TextView ongoingLabel = text(new TextView(context), Color.WHITE, false);
        ongoingLabel.setText(R.string.island_call);
        ongoingTime = text(new Chronometer(context), Color.WHITE, true);
        contents[ONGOING_CALL] = ends(ongoingLabel, ongoingTime);

        for (View content : contents) {
            content.setVisibility(View.GONE);
            pill.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    /** One line: a label at the start, a value at the end. */
    private LinearLayout ends(TextView label, TextView value) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(COMPACT_SIDE_DP), 0, dp(COMPACT_SIDE_DP), 0);
        row.addView(label, rest());
        row.addView(value);
        return row;
    }

    /** A round picture with two lines beside it. */
    private LinearLayout pictured(ImageView picture, View lines) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(picture, new LinearLayout.LayoutParams(dp(36), dp(36)));
        row.addView(lines, rest());
        return row;
    }

    /** Two lines, one over the other. */
    private LinearLayout lines(TextView first, TextView second) {
        LinearLayout lines = new LinearLayout(context);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setPadding(dp(10), 0, dp(10), 0);
        lines.addView(first);
        LinearLayout.LayoutParams close = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        close.topMargin = -dp(4); // the font leaves more room between lines than the design
        lines.addView(second, close);
        return lines;
    }

    /** In a row: the width the others leave. */
    private static LinearLayout.LayoutParams rest() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    /** A cover image view with rounded corners and a placeholder colour. */
    private ImageView artView(float radiusDp) {
        ImageView art = new ImageView(context);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xFF2C2C2E); // shown when there is no cover
        shape.setCornerRadius(dp(radiusDp));
        art.setBackground(shape);
        art.setClipToOutline(true);
        return art;
    }

    /** A transport button for the expanded player. */
    private ImageView mediaButton(int iconRes, int action) {
        ImageView button = new ImageView(context);
        button.setImageResource(iconRes);
        int pad = dp(10);
        button.setPadding(pad, pad, pad, pad);
        button.setOnClickListener(view -> sendMediaAction(action));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(48));
        params.setMargins(dp(18), 0, dp(18), 0);
        button.setLayoutParams(params);
        return button;
    }

    /** A round button with a telephone, turned by some degrees. */
    private View callButton(int color, int description, float turned, Runnable action) {
        FrameLayout button = new FrameLayout(context);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        button.setBackground(circle);
        ImageView phone = new ImageView(context);
        phone.setImageResource(R.drawable.ic_island_call);
        phone.setRotation(turned);
        button.addView(phone, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        button.setContentDescription(context.getString(description));
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(36), dp(36));
        params.setMarginStart(dp(3));
        button.setLayoutParams(params);
        return button;
    }

    /** Makes it a single line in the island's font. */
    private <T extends TextView> T text(T view, int color, boolean bold) {
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP,
                TEXT_DP * Math.min(MAX_FONT_SCALE, context.getResources().getConfiguration().fontScale));
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        view.setTypeface(context.getResources().getFont(net.prototux.aare.R.font.source_sans));
        view.setFontVariationSettings(bold ? "'wght' 700" : "'wght' 400");
        view.setFontFeatureSettings("tnum"); // a running time doesn't wobble
        return view;
    }

    /** FrameLayout params with gravity and start / end margins. */
    private static FrameLayout.LayoutParams frame(int width, int height, int gravity, int start, int end) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, gravity);
        params.setMarginStart(start);
        params.setMarginEnd(end);
        return params;
    }

    /** Converts dp to pixels. */
    private int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
