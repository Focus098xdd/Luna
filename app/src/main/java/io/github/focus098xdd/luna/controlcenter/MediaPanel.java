package io.github.focus098xdd.luna.controlcenter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.DesignScale;

import java.util.Locale;

/**
 * The control center's big Now Playing view: tapping the media card (not its buttons) grows
 * this panel out of it in place of the modules, like the Wi-Fi / Bluetooth selector
 * ({@link ConnectivityPanel}). Large cover art, title, artist (or the player app), a progress
 * bar that can be dragged to seek, elapsed / remaining time, and big previous / play-pause /
 * next buttons. Tapping the cover or title opens the player. Follows the control center's
 * media session ({@link Host#controller()}); without one it shows "Not Playing" and the
 * buttons fall back to media keys.
 */
final class MediaPanel {
    /** What the panel needs from the control center. */
    interface Host {
        /** The session shown in the media card, or null. */
        MediaController controller();

        /** Something is playing (session state, or the audio system without a session). */
        boolean isPlaying();

        /** -1 previous, 0 play / pause, 1 next. */
        void transport(int action);

        void openPlayer();

        String appLabel(String packageName);
    }

    // Design units for the artwork inside the panel; the panel itself covers the module area
    // (see DesignScale.controlPanel*).
    private static final float WIDTH = 400f;
    private static final float RADIUS = 34f;
    private static final float PADDING = 28f;
    private static final long TICK_MS = 500;
    private static final int SECONDARY = 0x99FFFFFF;

    private final Context context;
    private final ViewGroup root;
    private final DesignScale scale;
    private final Host host;
    private final boolean opaque;
    private final View[] modules;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ControlCenterController.CardDecorator decorator;

    private FrameLayout panel;
    private ImageView artwork;
    private TextView title;
    private TextView subtitle;
    private ProgressBar progress;
    private TextView elapsed;
    private TextView remaining;
    private ImageView playButton;
    private boolean open;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateProgress();
            if (open) handler.postDelayed(this, TICK_MS);
        }
    };

    /** modules are the views the panel replaces while open; opaque = no blur behind (over other apps). */
    MediaPanel(Context context, ViewGroup root, DesignScale scale, Host host, boolean opaque, View[] modules) {
        this.context = context;
        this.root = root;
        this.scale = scale;
        this.host = host;
        this.opaque = opaque;
        this.modules = modules;
    }

    /** Restyles the panel background when it is built (Liquid Glass on the home screen). */
    void setDecorator(ControlCenterController.CardDecorator decorator) {
        this.decorator = decorator;
    }

    /** True while the Now Playing view is shown. */
    boolean isOpen() {
        return open;
    }

    /** Grows out of {@code from} (the media card). */
    void open(View from) {
        if (panel == null) build();
        open = true;
        onMediaChanged();
        handler.removeCallbacks(tick);
        handler.post(tick);

        for (View module : modules) {
            module.animate().cancel();
            module.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setStartDelay(0).setDuration(160)
                    .withEndAction(() -> {
                        if (open) module.setVisibility(View.INVISIBLE);
                    }).start();
        }
        panel.setVisibility(View.VISIBLE);
        panel.setPivotX(from.getX() + from.getWidth() / 2f - leftPx());
        panel.setPivotY(from.getY() + from.getHeight() / 2f - scale.controlPanelTop());
        panel.setAlpha(0f);
        panel.setScaleX(0.45f);
        panel.setScaleY(0.45f);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(380)
                .setInterpolator(new OvershootInterpolator(1.0f)).start();
        artwork.setScaleX(0.85f);
        artwork.setScaleY(0.85f);
        artwork.animate().scaleX(1f).scaleY(1f).setStartDelay(80).setDuration(420)
                .setInterpolator(new OvershootInterpolator(1.4f)).start();
    }

    /** Back to the modules ({@code animated}), or gone at once when the control center closes. */
    void close(boolean animated) {
        if (!open) return;
        open = false;
        handler.removeCallbacksAndMessages(null);
        for (View module : modules) {
            module.animate().cancel();
            module.setVisibility(View.VISIBLE);
            if (animated) {
                module.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(80).setDuration(240)
                        .setInterpolator(new OvershootInterpolator(1.0f)).start();
            } else {
                module.setAlpha(1f);
                module.setScaleX(1f);
                module.setScaleY(1f);
            }
        }
        panel.animate().cancel();
        if (!animated) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(200)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    if (!open) panel.setVisibility(View.GONE);
                }).start();
    }

    /** The session, its metadata or its playback state changed. */
    void onMediaChanged() {
        if (!open || panel == null) return;
        MediaController controller = host.controller();
        MediaMetadata metadata = controller == null ? null : controller.getMetadata();
        String player = controller == null ? null : host.appLabel(controller.getPackageName());
        String songTitle = ControlCenterController.metadataText(metadata,
                MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = ControlCenterController.metadataText(metadata,
                MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        boolean playing = host.isPlaying();
        if (songTitle == null && player == null) {
            title.setText(playing ? R.string.control_playing : R.string.control_not_playing);
            subtitle.setText(null);
        } else {
            title.setText(songTitle != null ? songTitle : player);
            subtitle.setText(artist != null ? artist : (songTitle != null ? player : null));
        }
        Bitmap art = ControlCenterController.metadataBitmap(metadata);
        artwork.setImageBitmap(art);
        playButton.setImageResource(playing ? R.drawable.ic_track_pause : R.drawable.ic_track_play);
        updateProgress();
    }

    /** Position from the playback state, extrapolated while playing. */
    private void updateProgress() {
        MediaController controller = host.controller();
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        MediaMetadata metadata = controller == null ? null : controller.getMetadata();
        long duration = metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (state == null || duration <= 0) {
            progress.setFraction(0f);
            progress.setSeekable(false);
            elapsed.setText(null);
            remaining.setText(null);
            return;
        }
        long position = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING && state.getLastPositionUpdateTime() > 0) {
            long since = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
            position += (long) (since * state.getPlaybackSpeed());
        }
        position = Math.max(0, Math.min(duration, position));
        progress.setSeekable((state.getActions() & PlaybackState.ACTION_SEEK_TO) != 0);
        if (!progress.isDragging()) {
            progress.setFraction(position / (float) duration);
            elapsed.setText(time(position));
            remaining.setText(context.getString(R.string.media_remaining, time(duration - position)));
        }
    }

    /** Seeks the player to fraction (0 to 1) of the track. */
    private void seekTo(float fraction) {
        MediaController controller = host.controller();
        MediaMetadata metadata = controller == null ? null : controller.getMetadata();
        long duration = metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (duration <= 0) return;
        controller.getTransportControls().seekTo((long) (fraction * duration));
    }

    /** Formats milliseconds as m:ss, or h:mm:ss from an hour. */
    static String time(long millis) {
        long seconds = millis / 1000;
        long hours = seconds / 3600;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, (seconds / 60) % 60, seconds % 60);
        }
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    // ---- Views ----

    /** Creates the view: cover, titles, progress bar, times and transport buttons. */
    private void build() {
        panel = new FrameLayout(context);
        float radius = scale.px(RADIUS);
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, opaque
                ? new int[] { 0xF2343438, 0xF5242426 }
                : new int[] { context.getColor(R.color.control_glass_top), context.getColor(R.color.control_glass_bottom) });
        background.setCornerRadius(radius);
        background.setStroke(Math.max(1, scale.dp(1)), 0x2EFFFFFF);
        panel.setBackground(background);
        panel.setClickable(true); // taps inside never reach the control center's blank-space close
        if (decorator != null) decorator.decorate(panel, radius);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = scale.px(PADDING);
        column.setPadding(pad, pad, pad, pad);
        panel.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        int artSize = scale.px(WIDTH - 2 * PADDING);
        artwork = new ImageView(context);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable artShape = new GradientDrawable();
        artShape.setColor(0x33FFFFFF); // shown when there is no cover
        artShape.setCornerRadius(scale.px(24));
        artwork.setBackground(artShape);
        artwork.setClipToOutline(true);
        artwork.setElevation(scale.px(10));
        artwork.setOnClickListener(view -> host.openPlayer());
        column.addView(artwork, new LinearLayout.LayoutParams(artSize, artSize));

        LinearLayout titles = new LinearLayout(context);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setOnClickListener(view -> host.openPlayer());
        title = text(22, Color.WHITE, true);
        subtitle = text(15, SECONDARY, false);
        subtitle.setPadding(0, scale.px(4), 0, 0);
        titles.addView(title);
        titles.addView(subtitle);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = scale.px(20);
        column.addView(titles, titleParams);

        progress = new ProgressBar(context);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                scale.px(28));
        progressParams.topMargin = scale.px(12);
        column.addView(progress, progressParams);

        FrameLayout times = new FrameLayout(context);
        elapsed = text(12, SECONDARY, false);
        remaining = text(12, SECONDARY, false);
        times.addView(elapsed, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START));
        times.addView(remaining, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END));
        column.addView(times, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout controls = new LinearLayout(context);
        controls.setGravity(Gravity.CENTER);
        controls.addView(transportButton(R.drawable.ic_track_previous, -1, 40));
        playButton = transportButton(R.drawable.ic_track_play, 0, 56);
        controls.addView(playButton);
        controls.addView(transportButton(R.drawable.ic_track_next, 1, 40));
        column.addView(controls, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                scale.controlPanelWidth(), scale.controlPanelHeight());
        params.setMarginStart(leftPx());
        params.leftMargin = leftPx();
        params.topMargin = scale.controlPanelTop();
        panel.setVisibility(View.GONE);
        root.addView(panel, params);
    }

    /** The panel's left edge: the media card's left, plus a phone's spare width beside the canvas. */
    private int leftPx() {
        return scale.controlPanelLeft() + scale.extraWidthPx();
    }

    /** A previous / play-pause / next button with press feedback; action -1, 0 or 1. */
    @SuppressLint("ClickableViewAccessibility")
    private ImageView transportButton(int iconRes, int action, float sizeDesign) {
        ImageView button = new ImageView(context);
        button.setImageResource(iconRes);
        int pad = scale.px(10);
        button.setPadding(pad, pad, pad, pad);
        button.setOnClickListener(view -> {
            host.transport(action);
            handler.postDelayed(this::onMediaChanged, 400); // players update a moment later
        });
        button.setOnTouchListener((view, event) -> {
            int masked = event.getActionMasked();
            if (masked == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.85f).scaleY(0.85f).setDuration(90)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else if (masked == MotionEvent.ACTION_UP || masked == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new OvershootInterpolator(2f)).start();
            }
            return false;
        });
        int size = scale.px(sizeDesign + 20);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        params.setMargins(scale.px(16), 0, scale.px(16), 0);
        button.setLayoutParams(params);
        return button;
    }

    /** A single-line Inter text view in design units. */
    private TextView text(float sizeDesign, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(sizeDesign));
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setTypeface(context.getResources().getFont(R.font.inter), bold ? Typeface.BOLD : Typeface.NORMAL);
        }
        return view;
    }

    /** A thin rounded bar; dragging it (when the player allows seeking) seeks on release. */
    private final class ProgressBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fraction;
        private boolean seekable;
        private boolean dragging;

        /** Creates the bar (not seekable until a player allows it). */
        ProgressBar(Context context) {
            super(context);
        }

        /** Sets the filled part, 0 to 1. */
        void setFraction(float value) {
            fraction = Math.max(0f, Math.min(1f, value));
            invalidate();
        }

        /** Whether dragging is allowed (the player supports seeking). */
        void setSeekable(boolean value) {
            seekable = value;
        }

        /** True while the user drags the bar. */
        boolean isDragging() {
            return dragging;
        }

        /** Draws the track and the filled part (thicker while dragging). */
        @Override protected void onDraw(Canvas canvas) {
            float thickness = scale.px(dragging ? 10 : 6);
            float top = (getHeight() - thickness) / 2f;
            float radius = thickness / 2f;
            paint.setColor(0x40FFFFFF);
            canvas.drawRoundRect(0, top, getWidth(), top + thickness, radius, radius, paint);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(0, top, Math.max(thickness, getWidth() * fraction), top + thickness,
                    radius, radius, paint);
        }

        /** Follows a drag and seeks on release. */
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!seekable) return false;
            float value = event.getX() / Math.max(1, getWidth());
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    setFraction(value);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    setFraction(value);
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    setFraction(value);
                    seekTo(fraction);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    invalidate();
                    return true;
                default:
                    return false;
            }
        }
    }
}
