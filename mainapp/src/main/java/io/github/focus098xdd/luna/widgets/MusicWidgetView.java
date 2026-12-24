package io.github.focus098xdd.luna.widgets;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import io.github.focus098xdd.luna.MediaListenerService;
import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.controlcenter.ControlCenterController;

import java.util.List;

/**
 * Music (Now Playing) widget on a card tinted with the cover's colour. Small: cover, title,
 * artist and a play / pause button. Medium: a big cover with previous / play-pause / next.
 * Large: adds a progress bar. Tapping anywhere else opens the player. It follows the playing
 * (else most recent) media session, which needs Luna's notification access
 * ({@link MediaListenerService}); without it a tap asks for that access.
 */
final class MusicWidgetView extends WidgetView {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int FAINT = 0xB3FFFFFF;

    private final MediaSessionManager sessions;
    private final ComponentName listenerComponent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final RectF coverRect = new RectF();
    private final RectF previousRect = new RectF();
    private final RectF playRect = new RectF();
    private final RectF nextRect = new RectF();
    private final RectF bar = new RectF();
    private MediaController controller;
    private boolean tracking;
    private Bitmap cover;
    private int tint;
    private Shader background;
    private int backgroundTint;
    private float backgroundHeight;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = this::choose;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            restartTicking();
            invalidate();
        }

        @Override public void onMetadataChanged(MediaMetadata metadata) {
            readCover();
            invalidate();
        }

        @Override public void onSessionDestroyed() {
            reloadSessions();
        }
    };
    private final MediaListenerService.Listener accessListener = new MediaListenerService.Listener() {
        @Override public void onListenerConnected() {
            track();
        }
    };

    /** A music widget of the given size. */
    MusicWidgetView(Context context, WidgetCatalog.Size size) {
        super(context, size);
        sessions = context.getSystemService(MediaSessionManager.class);
        listenerComponent = MediaListenerService.component(context);
    }

    /** Starts following media sessions (once Luna has notification access). */
    @Override void onStart() {
        if (preview) return;
        MediaListenerService.addListener(accessListener);
        track();
    }

    /** Stops following media sessions. */
    @Override void onStop() {
        MediaListenerService.removeListener(accessListener);
        if (tracking) {
            sessions.removeOnActiveSessionsChangedListener(sessionsListener);
            tracking = false;
        }
        setController(null);
    }

    /** The large widget's progress bar moves once a second while something plays. */
    @Override long tickInterval() {
        return size == WidgetCatalog.Size.LARGE && controller != null
                && ControlCenterController.isPlaying(controller) ? 1000 : 0;
    }

    /** Listens for session changes if allowed to, and picks the session to show. */
    private void track() {
        if (sessions == null || tracking || !MediaListenerService.hasAccess(getContext())) return;
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, handler);
            tracking = true;
            reloadSessions();
        } catch (SecurityException ignored) { }
    }

    /** Re-reads the active sessions. */
    private void reloadSessions() {
        if (!tracking) return;
        try {
            choose(sessions.getActiveSessions(listenerComponent));
        } catch (SecurityException e) {
            setController(null);
        }
    }

    /** Shows the playing session if there is one, otherwise the most recently active one. */
    private void choose(List<MediaController> controllers) {
        MediaController chosen = null;
        if (controllers != null) {
            for (MediaController candidate : controllers) {
                if (ControlCenterController.isPlaying(candidate)) {
                    chosen = candidate;
                    break;
                }
            }
            if (chosen == null && !controllers.isEmpty()) chosen = controllers.get(0);
        }
        setController(chosen);
    }

    /** Switches the session shown, moving the callback over. */
    private void setController(MediaController next) {
        boolean same = next != null && controller != null
                && next.getSessionToken().equals(controller.getSessionToken());
        if (!same) {
            if (controller != null) controller.unregisterCallback(callback);
            controller = next;
            if (next != null) next.registerCallback(callback, handler);
        }
        readCover();
        restartTicking();
        invalidate();
    }

    /** Takes the session's cover art and the colour the card is tinted with. */
    private void readCover() {
        Bitmap art = controller == null ? null : ControlCenterController.metadataBitmap(controller.getMetadata());
        if (art == cover) return;
        cover = art;
        tint = art == null ? 0 : averageColor(art);
    }

    /** The average colour of a bitmap, darkened enough for white text. */
    private static int averageColor(Bitmap bitmap) {
        Bitmap tiny = Bitmap.createScaledBitmap(bitmap, 4, 4, true);
        int red = 0;
        int green = 0;
        int blue = 0;
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                int pixel = tiny.getPixel(x, y);
                red += Color.red(pixel);
                green += Color.green(pixel);
                blue += Color.blue(pixel);
            }
        }
        if (tiny != bitmap) tiny.recycle();
        float[] hsv = new float[3];
        Color.RGBToHSV(red / 16, green / 16, blue / 16, hsv);
        hsv[2] = Math.min(hsv[2], 0.62f);
        return Color.HSVToColor(hsv);
    }

    /** Buttons control playback; anywhere else opens the player (or asks for access). */
    @Override void onTap(float x, float y) {
        if (!MediaListenerService.hasAccess(getContext())) {
            MediaListenerService.requestAccess(getContext(), this::track);
            return;
        }
        if (previousRect.contains(x, y)) {
            transport(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        } else if (nextRect.contains(x, y)) {
            transport(KeyEvent.KEYCODE_MEDIA_NEXT);
        } else if (playRect.contains(x, y)) {
            transport(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        } else {
            openPlayer();
        }
    }

    /** Previous / play-pause / next on the shown session, or as a media key without one. */
    private void transport(int keyCode) {
        if (controller != null) {
            MediaController.TransportControls controls = controller.getTransportControls();
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                controls.skipToPrevious();
            } else if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                controls.skipToNext();
            } else if (ControlCenterController.isPlaying(controller)) {
                controls.pause();
            } else {
                controls.play();
            }
            return;
        }
        AudioManager audio = getContext().getSystemService(AudioManager.class);
        if (audio == null) return;
        long now = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    /** Opens the player's own screen: its session activity, else its launcher. */
    private void openPlayer() {
        if (controller == null) return;
        PendingIntent session = controller.getSessionActivity();
        if (session != null && MediaListenerService.send(getContext(), session)) return;
        Intent launch = getContext().getPackageManager().getLaunchIntentForPackage(controller.getPackageName());
        if (launch == null) return;
        try {
            getContext().startActivity(launch);
        } catch (RuntimeException ignored) { }
    }

    /** Draws the tinted card, cover, texts and controls for this size. */
    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        drawBackground(canvas);
        MediaMetadata metadata = controller == null ? null : controller.getMetadata();
        String title = ControlCenterController.metadataText(metadata, MediaMetadata.METADATA_KEY_TITLE,
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = ControlCenterController.metadataText(metadata, MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (title == null) title = getContext().getString(R.string.control_not_playing);
        if (artist == null) artist = getContext().getString(R.string.widget_music);
        boolean playing = controller != null && ControlCenterController.isPlaying(controller);
        int playIcon = playing ? R.drawable.ic_track_pause : R.drawable.ic_track_play;
        previousRect.setEmpty();
        nextRect.setEmpty();

        switch (size) {
            case SMALL: {
                coverRect.set(18 * u, 18 * u, 110 * u, 110 * u);
                drawCover(canvas, 14 * u);
                float cx = width - 44 * u;
                float cy = 64 * u;
                fill(0x33FFFFFF);
                canvas.drawCircle(cx, cy, 26 * u, paint);
                drawIcon(canvas, playIcon, cx, cy, 26 * u, WHITE);
                playRect.set(cx - 38 * u, cy - 38 * u, cx + 38 * u, cy + 38 * u);
                font(17, WHITE, true, Paint.Align.LEFT);
                drawLine(canvas, title, 18 * u, height - 54 * u, width - 36 * u);
                font(15, FAINT, false, Paint.Align.LEFT);
                drawLine(canvas, artist, 18 * u, height - 30 * u, width - 36 * u);
                break;
            }
            case MEDIUM: {
                float side = height - 36 * u;
                coverRect.set(18 * u, 18 * u, 18 * u + side, 18 * u + side);
                drawCover(canvas, 20 * u);
                float left = coverRect.right + 24 * u;
                float room = width - left - 22 * u;
                font(22, WHITE, true, Paint.Align.LEFT);
                drawLine(canvas, title, left, 56 * u, room);
                font(17, FAINT, false, Paint.Align.LEFT);
                drawLine(canvas, artist, left, 84 * u, room);
                drawControls(canvas, left + room / 2f, height - 62 * u, room / 3.2f, 34 * u, playIcon);
                break;
            }
            case LARGE:
            default: {
                float side = Math.min(width - 160 * u, height - 210 * u);
                coverRect.set((width - side) / 2f, 26 * u, (width + side) / 2f, 26 * u + side);
                drawCover(canvas, 24 * u);
                font(24, WHITE, true, Paint.Align.CENTER);
                drawLine(canvas, title, width / 2f, coverRect.bottom + 44 * u, width - 60 * u);
                font(18, FAINT, false, Paint.Align.CENTER);
                drawLine(canvas, artist, width / 2f, coverRect.bottom + 72 * u, width - 60 * u);
                float barY = coverRect.bottom + 96 * u;
                bar.set(40 * u, barY - 3 * u, width - 40 * u, barY + 3 * u);
                fill(0x40FFFFFF);
                canvas.drawRoundRect(bar, 3 * u, 3 * u, paint);
                bar.right = bar.left + bar.width() * progress(metadata);
                fill(WHITE);
                canvas.drawRoundRect(bar, 3 * u, 3 * u, paint);
                drawControls(canvas, width / 2f, (barY + height) / 2f + 2 * u, 110 * u, 36 * u, playIcon);
                break;
            }
        }
    }

    /** Previous, play / pause and next around pixel (cx, cy), spacing px apart; remembers their tap areas. */
    private void drawControls(Canvas canvas, float cx, float cy, float spacing, float iconSize, int playIcon) {
        drawIcon(canvas, R.drawable.ic_track_previous, cx - spacing, cy, iconSize, WHITE);
        drawIcon(canvas, playIcon, cx, cy, iconSize * 1.25f, WHITE);
        drawIcon(canvas, R.drawable.ic_track_next, cx + spacing, cy, iconSize, WHITE);
        float reach = Math.min(spacing / 2f, iconSize * 1.2f);
        previousRect.set(cx - spacing - reach, cy - iconSize * 1.2f, cx - spacing + reach, cy + iconSize * 1.2f);
        playRect.set(cx - reach, cy - iconSize * 1.2f, cx + reach, cy + iconSize * 1.2f);
        nextRect.set(cx + spacing - reach, cy - iconSize * 1.2f, cx + spacing + reach, cy + iconSize * 1.2f);
    }

    /** The cover art in {@link #coverRect}, or a translucent tile with a play glyph. */
    private void drawCover(Canvas canvas, float radius) {
        if (cover != null) {
            drawBitmap(canvas, cover, coverRect, radius, 255);
            return;
        }
        fill(0x33FFFFFF);
        canvas.drawRoundRect(coverRect, radius, radius, paint);
        drawIcon(canvas, R.drawable.ic_track_play, coverRect.centerX(), coverRect.centerY(),
                coverRect.width() * 0.36f, 0xCCFFFFFF);
    }

    /** How far through the track playback is (0-1), extrapolated from the last reported position. */
    private float progress(MediaMetadata metadata) {
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        long duration = metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (state == null || duration <= 0) return 0f;
        long position = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING) {
            position += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime())
                    * state.getPlaybackSpeed());
        }
        return Math.max(0f, Math.min(1f, position / (float) duration));
    }

    /** Fills the card with a gradient of the cover's colour (Apple Music red without a cover). */
    private void drawBackground(Canvas canvas) {
        int top = tint == 0 ? 0xFFFA2D48 : tint;
        if (background == null || backgroundTint != top || backgroundHeight != getHeight()) {
            float[] hsv = new float[3];
            Color.colorToHSV(top, hsv);
            hsv[2] *= 0.55f;
            background = new LinearGradient(0, 0, 0, getHeight(), top, Color.HSVToColor(hsv), Shader.TileMode.CLAMP);
            backgroundTint = top;
            backgroundHeight = getHeight();
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(WHITE);
        paint.setShader(background);
        fillCard(canvas);
        paint.setShader(null);
    }
}
