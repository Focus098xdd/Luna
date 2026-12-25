package io.github.focus098xdd.luna.widgets;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.LunaTheme;
import io.github.focus098xdd.luna.widget.WidgetContract;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A widget from another app (module/widget). That app draws it into a picture in its own process and Luna only shows
 * the picture, so its code never runs with Luna's rights and can't crash Luna.
 */
final class CustomWidgetView extends WidgetView {
    private static final String TAG = "CustomWidgetView";
    private static final long MIN_UPDATE_MILLIS = 1000;
    /**
     * One thread for each provider, so a slow app holds up only its own widgets.
     * shortcut: an app that never answers keeps its thread until its process ends; Android has no timeout for this
     */
    private static final Map<String, ExecutorService> THREADS = new ConcurrentHashMap<>();

    private final String provider;
    private final String widgetId;
    private final ContentObserver changes = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            requestPicture();
        }
    };
    private Bitmap picture;
    /** What to say instead of a picture, or 0. */
    private int problem;
    private long updateMillis;
    private boolean waiting;
    /** Something changed while waiting for a picture, so that one is already old. */
    private boolean again;

    CustomWidgetView(Context context, WidgetCatalog.Size size, String provider, String widgetId) {
        super(context, size);
        this.provider = provider;
        this.widgetId = widgetId == null ? "preview" : widgetId;
    }

    @Override void onStart() {
        String authority = authority();
        if (authority != null) {
            try {
                getContext().getContentResolver().registerContentObserver(
                        Uri.parse("content://" + authority), true, changes);
            } catch (SecurityException e) {
                Log.w(TAG, "No updates from " + provider, e); // it still updates on its timer and when tapped
            }
        }
        requestPicture();
    }

    @Override void onStop() {
        getContext().getContentResolver().unregisterContentObserver(changes);
    }

    @Override long tickInterval() {
        return updateMillis;
    }

    @Override void onTick() {
        requestPicture();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        requestPicture();
    }

    @Override void onTap(float x, float y) {
        Bundle request = request();
        request.putFloat(WidgetContract.X, x / u);
        request.putFloat(WidgetContract.Y, y / u);
        ask(WidgetContract.TAP, request, answer -> {
            if (answer == null) return;
            open(answer);
            requestPicture();
        });
    }

    @Override protected void onDraw(Canvas canvas) {
        fillCard(canvas, getContext().getColor(R.color.widget_card));
        if (problem != 0) {
            font(17, getContext().getColor(R.color.widget_secondary), false, Paint.Align.CENTER);
            float baseline = getHeight() / 2f - 4 * u;
            for (String line : getContext().getString(problem).split("\n")) {
                drawLine(canvas, line, getWidth() / 2f, baseline, getWidth() - 24 * u);
                baseline += 24 * u;
            }
        } else if (picture != null) {
            drawBitmap(canvas, picture, card, RADIUS * u, 255);
        }
    }

    private void requestPicture() {
        if (getWidth() == 0 || !isAttachedToWindow()) return;
        if (waiting) {
            again = true;
            return;
        }
        waiting = true;
        ask(WidgetContract.DRAW, request(), answer -> {
            waiting = false;
            show(answer);
            if (again) {
                again = false;
                requestPicture();
            }
        });
    }

    /** Shows the answer's picture, or what is wrong. */
    private void show(Bundle answer) {
        Bitmap drawn = answer == null ? null : answer.getParcelable(WidgetContract.PICTURE);
        // The width was asked for; anything much bigger could be too large to draw.
        if (drawn != null && (drawn.getWidth() > getWidth() * 2 || drawn.getHeight() > getHeight() * 2)) drawn = null;
        if (drawn != null) picture = drawn;
        problem = drawn != null ? 0
                : authority() == null ? R.string.widget_custom_missing : R.string.widget_custom_failed;
        long wanted = answer == null ? 0 : answer.getLong(WidgetContract.UPDATE_MILLIS);
        long interval = wanted <= 0 ? 0 : Math.max(MIN_UPDATE_MILLIS, wanted);
        if (drawn != null && interval != updateMillis) {
            updateMillis = interval;
            restartTicking();
        }
        invalidate();
    }

    /** Opens the screen the tapped widget asked for, with that app's rights and not Luna's. */
    private void open(Bundle answer) {
        PendingIntent open = answer.getParcelable(WidgetContract.OPEN);
        if (open == null) return;
        Bundle options = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
        }
        try {
            open.send(getContext(), 0, null, null, null, null, options);
        } catch (PendingIntent.CanceledException e) {
            Log.w(TAG, "Can't open " + provider, e);
        }
    }

    private Bundle request() {
        Bundle request = new Bundle();
        request.putString(WidgetContract.ID, widgetId);
        request.putString(WidgetContract.SIZE, size.name());
        request.putInt(WidgetContract.WIDTH, getWidth());
        request.putBoolean(WidgetContract.DARK, LunaTheme.isDark(getContext()));
        request.putBoolean(WidgetContract.PREVIEW, preview);
        return request;
    }

    private interface Answer {
        /** Runs on the main thread; null if the app is gone or failed. */
        void onAnswer(Bundle answer);
    }

    /** Asks the widget's app off the main thread: Android may have to start it first. */
    private void ask(String method, Bundle request, Answer then) {
        THREADS.computeIfAbsent(provider, name -> Executors.newSingleThreadExecutor(work -> {
            Thread thread = new Thread(work, "widget " + name);
            thread.setDaemon(true);
            return thread;
        })).execute(() -> {
            Bundle answer = call(method, request);
            new Handler(Looper.getMainLooper()).post(() -> then.onAnswer(answer));
        });
    }

    private Bundle call(String method, Bundle request) {
        String authority = authority();
        if (authority == null) return null;
        // Unstable: with a normal client Android would end Luna too when the other app crashes.
        try (ContentProviderClient client = getContext().getContentResolver()
                .acquireUnstableContentProviderClient(authority)) {
            Bundle answer = client == null ? null : client.call(method, null, request);
            if (answer != null && answer.containsKey(WidgetContract.ERROR)) {
                Log.w(TAG, provider + ": " + answer.getString(WidgetContract.ERROR));
                return null;
            }
            if (answer != null) {
                // Read here, where a wrong type or a broken picture is caught.
                Bitmap ignoredPicture = answer.getParcelable(WidgetContract.PICTURE);
                PendingIntent ignoredOpen = answer.getParcelable(WidgetContract.OPEN);
            }
            return answer;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "No answer from " + provider, e);
            return null;
        }
    }

    /** Where to reach the provider, or null if its app isn't installed. */
    private String authority() {
        ComponentName component = ComponentName.unflattenFromString(provider);
        if (component == null) return null;
        try {
            return getContext().getPackageManager().getProviderInfo(component, 0).authority.split(";")[0];
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }
}
