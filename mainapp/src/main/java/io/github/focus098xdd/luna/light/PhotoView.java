package io.github.focus098xdd.luna.light;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The photo in the editor: drawn by {@link Develop}, zoomed and moved with the fingers. On top of it the taps that
 * select an object, or the crop's frame.
 */
@SuppressLint("ViewConstructor")
final class PhotoView extends FrameLayout {
    private static final String TAG = "LunaLight";
    private static final float MAX_ZOOM = 8f;
    private static final float HANDLE_DP = 30f;

    interface Listener {
        /** A tap on the photo, 0..1 from the photo's top left. */
        void onTap(float x, float y);

        /** The finger is held on the photo (true), or let go: shows it as it was. */
        void onHold(boolean held);

        /** The crop's frame was dragged; {@code crop} is in the frame. */
        void onCrop(float[] crop, boolean finished);
    }

    private final GLSurfaceView surface;
    private final Overlay overlay;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density = getResources().getDisplayMetrics().density;
    private final RectF frame = new RectF();
    Listener listener;

    // Written on the main thread, read on the GL thread:
    private volatile Bitmap photo;
    private volatile ByteBuffer masks;
    private volatile Develop.Look look;
    private volatile boolean photoChanged;
    private volatile boolean masksChanged;
    private volatile float[] clip;
    /** The longest side the GPU can draw; set on the GL thread. */
    private volatile int maxSide = 2048;
    /** Only on the GL thread. */
    private Develop develop;

    private float zoom = 1;
    private float moveX;
    private float moveY;
    /** While cropping: the crop, and the shape to keep (0 for any). */
    private float[] crop;
    private float cropShape;
    private List<Sam3.Tap> taps = new ArrayList<>();

    PhotoView(Context context) {
        super(context);
        surface = new GLSurfaceView(context);
        surface.setEGLContextClientVersion(3);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(new Renderer());
        surface.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        addView(surface, new LayoutParams(-1, -1));
        overlay = new Overlay(context);
        addView(overlay, new LayoutParams(-1, -1));
    }

    void onResume() {
        surface.onResume();
    }

    void onPause() {
        surface.onPause();
    }

    int maxSide() {
        return maxSide;
    }

    void setPhoto(Bitmap bitmap) {
        photo = bitmap;
        photoChanged = true;
        surface.requestRender();
    }

    /** One mask per byte, as {@link Develop#setMasks} takes them. */
    void setMasks(ByteBuffer pixels) {
        masks = pixels;
        masksChanged = true;
        surface.requestRender();
    }

    void setLook(Develop.Look value) {
        boolean reshaped = look == null || Math.abs(look.ratio - value.ratio) > 1e-4f;
        look = value;
        if (reshaped) {
            zoom = 1;
            moveX = moveY = 0;
        }
        place();
    }

    /** Shows the crop's frame, or hides it for null. */
    void setCrop(float[] value, float shape) {
        crop = value;
        cropShape = shape;
        place();
    }

    void setTaps(List<Sam3.Tap> value) {
        taps = value;
        overlay.invalidate();
    }

    /** Draws the photo with {@code with} into a bitmap whose longest side is {@code side}. */
    void render(Develop.Look with, int side, Consumer<Bitmap> done) {
        surface.queueEvent(() -> {
            if (develop == null || photo == null) return;
            update();
            Bitmap result = develop.render(with, side(side, with.ratio), side(side, 1 / with.ratio));
            main.post(() -> done.accept(result));
        });
    }

    /** Draws another bitmap of the same photo, a larger one, as large as it is; gives null if that fails. */
    void export(Bitmap full, Develop.Look with, Consumer<Bitmap> done) {
        surface.queueEvent(() -> {
            Bitmap result = null;
            try {
                if (develop != null) {
                    update();
                    develop.setPhoto(full);
                    int fullWidth = full.getWidth();
                    int fullHeight = full.getHeight();
                    full.recycle(); // the GPU has it: make room for the result
                    // The crop's own size in the photo's pixels, however it is turned.
                    float[] m = with.toPhoto;
                    double width = Math.hypot(m[0] * fullWidth, m[3] * fullHeight);
                    double height = Math.hypot(m[1] * fullWidth, m[4] * fullHeight);
                    double fit = Math.min(1, maxSide / Math.max(width, height));
                    result = develop.render(with, Math.max(1, (int) Math.round(width * fit)), Math.max(1, (int) Math.round(height * fit)));
                }
            } catch (OutOfMemoryError e) {
                Log.w(TAG, "Export", e);
            } finally {
                full.recycle();
                photoChanged = true; // back to the preview
            }
            Bitmap picture = result;
            surface.requestRender();
            main.post(() -> done.accept(picture));
        });
    }

    private static int side(int longest, float ratio) {
        return Math.max(1, Math.round(longest * Math.min(1, ratio)));
    }

    private void update() {
        if (photoChanged && photo != null) {
            photoChanged = false;
            develop.setPhoto(photo);
        }
        if (masksChanged) {
            masksChanged = false;
            develop.setMasks(masks);
        }
    }

    private final class Renderer implements GLSurfaceView.Renderer {
        @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            try {
                develop = new Develop(getContext());
                maxSide = Develop.maxSide();
                photoChanged = true;
                masksChanged = true;
            } catch (IOException e) {
                Log.e(TAG, "Can't draw", e);
            }
        }

        @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES30.glViewport(0, 0, width, height);
        }

        @Override public void onDrawFrame(GL10 gl) {
            GLES30.glClearColor(0, 0, 0, 1);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            float[] rect = clip;
            Develop.Look now = look;
            if (develop == null || photo == null || now == null || rect == null) return;
            update();
            develop.draw(now, rect[0], rect[1], rect[2], rect[3]);
        }
    }

    // ---- Where the photo is ----

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        place();
    }

    private void place() {
        if (look == null || getWidth() == 0 || getHeight() == 0) return;
        float margin = crop == null ? 0 : 18 * density; // room for the crop's handles
        float roomX = getWidth() - 2 * margin;
        float roomY = getHeight() - 2 * margin;
        float width = Math.min(roomX, roomY * look.ratio) * zoom;
        float height = width / look.ratio;
        float slackX = Math.max(0, (width - getWidth()) / 2);
        float slackY = Math.max(0, (height - getHeight()) / 2);
        moveX = Math.max(-slackX, Math.min(slackX, moveX));
        moveY = Math.max(-slackY, Math.min(slackY, moveY));
        float left = (getWidth() - width) / 2 + moveX;
        float top = (getHeight() - height) / 2 + moveY;
        frame.set(left, top, left + width, top + height);
        clip = new float[] { 2 * frame.left / getWidth() - 1, 1 - 2 * frame.top / getHeight(),
                2 * frame.right / getWidth() - 1, 1 - 2 * frame.bottom / getHeight() };
        surface.requestRender();
        overlay.invalidate();
    }

    /** The touches, the taps and the crop's frame. */
    private final class Overlay extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ScaleGestureDetector pinch;
        private final GestureDetector gestures;
        private boolean held;
        private int sides = -1; // of the crop being dragged, -1 for none
        private float startX;
        private float startY;
        private float[] startCrop;

        Overlay(Context context) {
            super(context);
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    float before = zoom;
                    zoom = Math.max(1, Math.min(MAX_ZOOM, zoom * detector.getScaleFactor()));
                    // the point between the fingers stays there
                    float x = detector.getFocusX() - getWidth() / 2f;
                    float y = detector.getFocusY() - getHeight() / 2f;
                    moveX = x - (x - moveX) * zoom / before;
                    moveY = y - (y - moveY) * zoom / before;
                    place();
                    return true;
                }
            });
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) {
                    return true;
                }

                @Override public boolean onScroll(MotionEvent first, MotionEvent event, float dx, float dy) {
                    moveX -= dx;
                    moveY -= dy;
                    place();
                    return true;
                }

                @Override public boolean onSingleTapUp(MotionEvent event) {
                    if (look == null || !frame.contains(event.getX(), event.getY())) return true;
                    float[] at = Geometry.apply(look.toPhoto, (event.getX() - frame.left) / frame.width(),
                            (event.getY() - frame.top) / frame.height());
                    listener.onTap(at[0], at[1]);
                    return true;
                }

                @Override public void onLongPress(MotionEvent event) {
                    held = true;
                    listener.onHold(true);
                }
            });
        }

        @SuppressLint("ClickableViewAccessibility") // a picture to touch: there is no single click to announce
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (crop != null) return dragCrop(event);
            pinch.onTouchEvent(event);
            gestures.onTouchEvent(event);
            int action = event.getActionMasked();
            if (held && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                held = false;
                listener.onHold(false);
            }
            return true;
        }

        private boolean dragCrop(MotionEvent event) {
            float x = event.getX();
            float y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sides = sidesAt(x, y);
                    startX = x;
                    startY = y;
                    startCrop = crop;
                    break;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (sides < 0) break;
                    crop = Geometry.drag(startCrop, sides, (x - startX) / frame.width(), (y - startY) / frame.height(), cropShape);
                    listener.onCrop(crop, event.getActionMasked() == MotionEvent.ACTION_UP);
                    invalidate();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (sides >= 0) listener.onCrop(crop, true);
                    sides = -1;
                    break;
                default:
            }
            return true;
        }

        /** The sides of the crop near the finger (see {@link Geometry#drag}), or -1 outside of it. */
        private int sidesAt(float x, float y) {
            RectF box = cropBox();
            float reach = HANDLE_DP * density;
            if (x < box.left - reach || x > box.right + reach || y < box.top - reach || y > box.bottom + reach) return -1;
            float reachX = Math.min(reach, box.width() / 3); // a small crop can still be moved
            float reachY = Math.min(reach, box.height() / 3);
            int found = 0;
            if (x < box.left + reachX) found |= 1;
            if (x > box.right - reachX) found |= 4;
            if (y < box.top + reachY) found |= 2;
            if (y > box.bottom - reachY) found |= 8;
            return found;
        }

        private RectF cropBox() {
            return new RectF(frame.left + crop[0] * frame.width(), frame.top + crop[1] * frame.height(),
                    frame.left + crop[2] * frame.width(), frame.top + crop[3] * frame.height());
        }

        @Override protected void onDraw(Canvas canvas) {
            if (look == null) return;
            if (crop != null) drawCrop(canvas);
            float[] toFrame = Geometry.invert(look.toPhoto);
            for (Sam3.Tap tap : taps) {
                float[] at = Geometry.apply(toFrame, tap.x, tap.y);
                float x = frame.left + at[0] * frame.width();
                float y = frame.top + at[1] * frame.height();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, y, 8 * density, paint);
                paint.setColor(tap.add ? 0xFF2FA84F : 0xFFD93A32);
                canvas.drawCircle(x, y, 6 * density, paint);
            }
        }

        private void drawCrop(Canvas canvas) {
            RectF box = cropBox();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xA0000000);
            canvas.drawRect(frame.left, frame.top, frame.right, box.top, paint);
            canvas.drawRect(frame.left, box.bottom, frame.right, frame.bottom, paint);
            canvas.drawRect(frame.left, box.top, box.left, box.bottom, paint);
            canvas.drawRect(box.right, box.top, frame.right, box.bottom, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0x80FFFFFF);
            paint.setStrokeWidth(density * 0.7f);
            for (int i = 1; i < 3; i++) {
                float x = box.left + box.width() * i / 3;
                float y = box.top + box.height() * i / 3;
                canvas.drawLine(x, box.top, x, box.bottom, paint);
                canvas.drawLine(box.left, y, box.right, y, paint);
            }
            paint.setColor(0xFFFFFFFF);
            paint.setStrokeWidth(density);
            canvas.drawRect(box, paint);
            paint.setStrokeWidth(3 * density);
            float arm = Math.min(20 * density, Math.min(box.width(), box.height()) / 3);
            for (int i = 0; i < 4; i++) {
                float x = i % 2 == 0 ? box.left : box.right;
                float y = i < 2 ? box.top : box.bottom;
                canvas.drawLine(x, y, x + (i % 2 == 0 ? arm : -arm), y, paint);
                canvas.drawLine(x, y, x, y + (i < 2 ? arm : -arm), paint);
            }
        }
    }
}
