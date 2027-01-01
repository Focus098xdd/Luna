package io.github.focus098xdd.luna.link;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.example.luna.common.Peer;
import com.example.luna.feature.link.LinkResult;
import com.example.luna.feature.link.LunaConnect;
import com.example.luna.feature.link.RemoteScreen;
import com.example.luna.feature.link.RemoteStroke;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.AppWindow;

import java.util.ArrayList;
import java.util.List;

/** A linked device's screen, full size, with its Back, Home and Recents. It ends when this is left. */
public final class RemoteActivity extends Activity implements RemoteScreen.Listener {
    static final String EXTRA_PEER = "peer";
    private static final float BAR_DP = 56f;

    private RemoteScreen screen;
    private PictureView picture;
    private TextView status;
    private LinearLayout root;
    private LinearLayout bar;
    private LinkUi ui;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Peer peer = LinkActivity.find(getIntent().getStringExtra(EXTRA_PEER));
        if (peer == null) {
            finish();
            return;
        }
        ui = new LinkUi(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        picture = new PictureView(this);
        picture.setContentDescription(getString(R.string.link_screen_of, peer.getName()));
        status = ui.label(getString(R.string.link_screen_waiting, peer.getName()), 16, Color.WHITE, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(ui.dp(40), 0, ui.dp(40), 0);
        FrameLayout stage = new FrameLayout(this);
        stage.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        stage.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        bar = new LinearLayout(this);
        addButton(R.drawable.ic_at_back, R.string.link_back, () -> screen.button("back"));
        addButton(R.drawable.ic_at_home, R.string.link_home, () -> screen.button("home"));
        addButton(R.drawable.ic_at_recents, R.string.link_recents, () -> screen.button("recents"));
        addButton(R.drawable.ic_maps_close, R.string.link_end, this::finish);
        root = new LinearLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(stage);
        root.addView(bar);
        arrange(getResources().getConfiguration());
        AppWindow.show(this, root);
        androidx.core.view.WindowInsetsControllerCompat bars = androidx.core.view.WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        screen = LunaConnect.openScreen(peer, this);
    }

    private void addButton(int icon, int name, Runnable action) {
        ImageView button = ui.iconButton(icon, name, action);
        button.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        button.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        bar.addView(button);
    }

    /** The buttons go below the picture, or beside it when this device lies on its side. */
    private void arrange(Configuration configuration) {
        boolean wide = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.getChildAt(0).setLayoutParams(wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1));
        bar.setLayoutParams(wide ? new LinearLayout.LayoutParams(ui.dp(BAR_DP), -1) : new LinearLayout.LayoutParams(-1, ui.dp(BAR_DP)));
        bar.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < bar.getChildCount(); i++) {
            bar.getChildAt(i).setLayoutParams(wide ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    @Override public void onConfigurationChanged(@NonNull Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (root != null) arrange(configuration);
    }

    /** Nobody watches any more: the other device stops showing its screen. */
    @Override protected void onStop() {
        super.onStop();
        if (screen != null) screen.close();
        finish();
    }

    @Override public void onPicture(@NonNull Bitmap image) {
        status.setVisibility(View.GONE);
        picture.show(image);
    }

    @Override public void onEnd(@NonNull LinkResult result) {
        Toast.makeText(this, result == LinkResult.OK ? R.string.link_screen_ended : LinkActivity.problem(result), Toast.LENGTH_LONG).show();
        finish();
    }

    /** Draws the newest picture and turns touches into gestures, sent when the last finger lifts. */
    private final class PictureView extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final RectF place = new RectF();
        private final SparseArray<Finger> down = new SparseArray<>();
        private final List<RemoteStroke> strokes = new ArrayList<>();
        private Bitmap image;
        private long startedAt;

        PictureView(Context context) {
            super(context);
        }

        void show(Bitmap image) {
            this.image = image;
            fit();
        }

        private void fit() {
            if (image != null) {
                float scale = Math.min(getWidth() / (float) image.getWidth(), getHeight() / (float) image.getHeight());
                float left = (getWidth() - image.getWidth() * scale) / 2f;
                float top = (getHeight() - image.getHeight() * scale) / 2f;
                place.set(left, top, left + image.getWidth() * scale, top + image.getHeight() * scale);
            }
            invalidate();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            fit();
        }

        @Override protected void onDraw(@NonNull Canvas canvas) {
            if (image == null) return;
            canvas.drawBitmap(image, null, place, paint);
            paint.setColor(0x66FFFFFF); // shows that the touch counts, before the other device answers
            for (int i = 0; i < down.size(); i++) canvas.drawCircle(down.valueAt(i).x, down.valueAt(i).y, ui.dp(18), paint);
            paint.setColor(Color.BLACK);
        }

        @SuppressLint("ClickableViewAccessibility") // it passes touches on; there is nothing to click here
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (image == null || place.isEmpty()) return true;
            int index = event.getActionIndex();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down.clear();
                    strokes.clear();
                    startedAt = event.getEventTime();
                    // fall through
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (place.contains(event.getX(index), event.getY(index))) {
                        down.put(event.getPointerId(index), new Finger(event.getEventTime() - startedAt, event.getX(index), event.getY(index)));
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    for (int i = 0; i < event.getPointerCount(); i++) {
                        Finger finger = down.get(event.getPointerId(i));
                        if (finger != null) finger.moveTo(event.getX(i), event.getY(i));
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_UP:
                    Finger lifted = down.get(event.getPointerId(index));
                    if (lifted != null) {
                        strokes.add(lifted.stroke(event.getEventTime() - startedAt));
                        down.remove(event.getPointerId(index));
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && !strokes.isEmpty()) screen.gesture(new ArrayList<>(strokes));
                    break;
                case MotionEvent.ACTION_CANCEL:
                    down.clear();
                    break;
                default:
                    break;
            }
            invalidate();
            return true;
        }

        /** One finger's way so far. */
        private final class Finger {
            private final long start;
            private final List<Float> points = new ArrayList<>();
            private float x;
            private float y;

            Finger(long start, float x, float y) {
                this.start = start;
                moveTo(x, y);
            }

            void moveTo(float newX, float newY) {
                if (!points.isEmpty() && newX == x && newY == y) return;
                x = newX;
                y = newY;
                points.add((x - place.left) / place.width());
                points.add((y - place.top) / place.height());
            }

            RemoteStroke stroke(long end) {
                float[] values = new float[points.size()];
                for (int i = 0; i < values.length; i++) values[i] = Math.max(0f, Math.min(1f, points.get(i)));
                return new RemoteStroke(start, Math.max(1, end - start), values);
            }
        }
    }
}
