package io.github.focus098xdd.luna.widget;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * A widget for Luna's home screen, living in your own app. Extend this, draw in {@link #onDraw}, and declare the
 * class as a provider in the manifest (see module/widget/README.md).
 *
 * <p>Luna starts your app when the widget is on screen, asks for a picture and reports taps. All methods run one at
 * a time on a background thread, so reading a file or a small web page here is fine.
 */
public abstract class LunaWidget extends ContentProvider {
    private static final String TAG = "LunaWidget";
    private static final int MAX_WIDTH = 2048;

    /** Draws the widget as it should look now. */
    protected abstract void onDraw(WidgetCanvas canvas);

    /**
     * The widget was tapped at (x, y), in widget units. Luna asks for a new picture afterwards. Return an intent to
     * open one of your screens, or null.
     */
    protected Intent onTap(String id, WidgetSize size, float x, float y) {
        return null;
    }

    /** How long until Luna asks for a new picture by itself while the widget is visible; 0 = never. At least 1000. */
    protected long updateMillis() {
        return 0;
    }

    /** Tells Luna that a widget has something new to show. Call it from anywhere in your app. */
    public static void update(Context context, Class<? extends LunaWidget> widget) {
        try {
            String authority = context.getPackageManager()
                    .getProviderInfo(new ComponentName(context, widget), 0).authority.split(";")[0];
            context.getContentResolver().notifyChange(Uri.parse("content://" + authority), null);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalArgumentException(widget.getName() + " is not in the manifest", e);
        }
    }

    /** Luna's requests. Other apps are refused: a widget may show something private. */
    @Override public final Bundle call(String method, String arg, Bundle extras) {
        if (!WidgetContract.LUNA_PACKAGE.equals(getCallingPackage())) throw new SecurityException("Only for Luna");
        Bundle answer = new Bundle();
        try {
            synchronized (this) {
                WidgetSize size = WidgetSize.valueOf(extras.getString(WidgetContract.SIZE));
                String id = extras.getString(WidgetContract.ID);
                if (WidgetContract.DRAW.equals(method)) {
                    answer.putParcelable(WidgetContract.PICTURE, draw(size, id, extras));
                    answer.putLong(WidgetContract.UPDATE_MILLIS, updateMillis());
                } else if (WidgetContract.TAP.equals(method)) {
                    Intent open = onTap(id, size, extras.getFloat(WidgetContract.X), extras.getFloat(WidgetContract.Y));
                    if (open != null) answer.putParcelable(WidgetContract.OPEN, PendingIntent.getActivity(getContext(), 0,
                            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT));
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, getClass().getName() + " failed to " + method, e);
            answer.putString(WidgetContract.ERROR, e.toString());
        }
        return answer;
    }

    private Bitmap draw(WidgetSize size, String id, Bundle request) {
        int width = Math.max(1, Math.min(MAX_WIDTH, request.getInt(WidgetContract.WIDTH)));
        float scale = (float) width / size.width;
        Bitmap bitmap = Bitmap.createBitmap(width, Math.round(size.height * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        onDraw(new WidgetCanvas(getContext(), canvas, size, id, request.getBoolean(WidgetContract.DARK),
                request.getBoolean(WidgetContract.PREVIEW)));
        return bitmap;
    }

    // A widget is a provider only so that Luna can start and reach it. It holds no rows.

    @Override public boolean onCreate() {
        return true;
    }

    @Override public final Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        return null;
    }

    @Override public final String getType(Uri uri) {
        return null;
    }

    @Override public final Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override public final int delete(Uri uri, String where, String[] args) {
        return 0;
    }

    @Override public final int update(Uri uri, ContentValues values, String where, String[] args) {
        return 0;
    }
}
