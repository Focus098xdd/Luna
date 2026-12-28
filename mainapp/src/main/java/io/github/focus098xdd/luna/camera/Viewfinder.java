package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The camera's picture on the screen, drawn on the GPU with the aids and the LUT (assets/camera/viewfinder.frag), and over
 * it the frosted glass the controls stand on (glass.frag). It also measures the picture, and draws it into the recorder
 * when the LUT is to be saved.
 */
@SuppressLint("ViewConstructor")
final class Viewfinder extends GLSurfaceView implements GLSurfaceView.Renderer {
    static final int BINS = 64;
    private static final int MEASURE_WIDTH = 160;
    private static final int MEASURE_HEIGHT = 90;
    private static final long MEASURE_EVERY_MS = 100;
    /** The glass shows a copy that is this much smaller than the screen. */
    private static final int GLASS_SCALE = 8;
    private static final float GLASS_BLUR_DP = 22;
    /** Numbers for each piece in {@link #setGlass}. */
    static final int GLASS = 6;
    private static final int EGL_RECORDABLE = 0x3142;
    private static final int[] PEAKING = { 0xFFFF2D2D, 0xFF35E04A, 0xFF3D8BFF, 0xFFFFFFFF, 0xFFFFD60A };

    interface Listener {
        /** The camera can draw into this now. An earlier one is gone. */
        void onTexture(SurfaceTexture texture);

        /** The picture's shape or place may have changed: {@link #picture()}. */
        void onPlaced();

        /** @param bins how many pixels are how bright, for red, then green, then blue; @param brightness the average, 0..1 */
        void onMeasured(int[] bins, float brightness);
    }

    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Integer> uniforms = new HashMap<>();
    private final float[] toFrame = new float[16];
    private final float density = getResources().getDisplayMetrics().density;
    private final float stripe = 5 * density;

    // Written on the main or the camera's thread, read on the GL thread:
    private volatile Settings settings;
    private volatile Lut lut;
    private volatile boolean lutChanged;
    private volatile Size frame = new Size(16, 9);
    private volatile int sensor = 90;
    private volatile int display;
    /** What the controls take: left, top, right, bottom. */
    private volatile float[] taken = new float[4];
    private volatile float[] glass = new float[0];

    // Only on the GL thread:
    private SurfaceTexture texture;
    private int program;
    private int glassProgram;
    private final int[] textures = new int[3]; // the camera's, the LUT, the measured copy
    private final int[] measured = new int[1];
    private final int[] copies = new int[2]; // of the screen: small, and softened
    private final int[] copied = new int[2];
    private int width;
    private int height;
    private long lastMeasured;
    private EGLSurface recorder;
    private Size recorded;
    private final ByteBuffer pixels = ByteBuffer.allocateDirect(MEASURE_WIDTH * MEASURE_HEIGHT * 4);

    Viewfinder(Context context, Settings settings, Listener listener) {
        super(context);
        this.settings = settings;
        this.listener = listener;
        setEGLContextClientVersion(3);
        setEGLConfigChooser((egl, screen) -> {
            EGLConfig config = config(egl, screen, true); // so that the recorder's surface can be drawn to as well
            return config != null ? config : config(egl, screen, false);
        });
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    private static EGLConfig config(EGL10 egl, javax.microedition.khronos.egl.EGLDisplay screen, boolean recordable) {
        // With alpha, though nothing is see-through: encoders misread pixels of three bytes.
        int[] wanted = { EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, recordable ? EGL_RECORDABLE : EGL10.EGL_NONE, 1, EGL10.EGL_NONE };
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        return egl.eglChooseConfig(screen, wanted, configs, 1, count) && count[0] > 0 ? configs[0] : null;
    }

    // ---- From other threads ----

    void setSettings(Settings settings) {
        this.settings = settings;
        requestRender();
    }

    void setLut(Lut lut) {
        this.lut = lut;
        lutChanged = true;
        requestRender();
    }

    /** What the camera sends: its size, and how its sensor is turned. */
    void setFrame(Size size, int sensor) {
        frame = size;
        this.sensor = sensor;
        main.post(this::placed);
    }

    /** Where the controls are, so that the picture isn't under them if there is room for both. */
    void setTaken(float left, float top, float right, float bottom) {
        taken = new float[] { left, top, right, bottom };
        placed();
    }

    /**
     * Where there is frosted glass over the picture, for each piece: left, top, right, bottom and the corners' radius in
     * pixels, and how dark it is, 0..1.
     */
    void setGlass(float[] glass) {
        this.glass = glass;
        requestRender();
    }

    private void placed() {
        requestRender();
        listener.onPlaced();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        main.post(this::placed); // not while everything is being laid out
    }

    /** @param rotation one of Surface.ROTATION_* */
    void setDisplay(int rotation) {
        display = rotation;
        placed();
    }

    /** Width / height of the picture as it stands on the screen. */
    float shape() {
        float shape = Lens.shape(frame);
        return (sensor / 90 + display) % 2 == 0 ? shape : 1 / shape;
    }

    /** Where the picture is in this view. */
    RectF picture() {
        float[] at = place(getWidth(), getHeight());
        return new RectF(at[0], at[1], at[2], at[3]);
    }

    private float[] place(int width, int height) {
        float[] edges = taken;
        return Framing.place(width, height, shape(), edges[0], edges[1], edges[2], edges[3]);
    }

    /** Draws every new frame into {@code surface} too, with the LUT; null stops it. Returns when that is done. */
    void record(Surface surface, Size size) {
        Object done = new Object();
        boolean[] ready = new boolean[1];
        queueEvent(() -> {
            if (recorder != null) EGL14.eglDestroySurface(EGL14.eglGetCurrentDisplay(), recorder);
            recorder = null;
            if (surface != null) {
                EGLDisplay screen = EGL14.eglGetCurrentDisplay();
                android.opengl.EGLConfig[] config = new android.opengl.EGLConfig[1];
                int[] id = new int[1];
                EGL14.eglQueryContext(screen, EGL14.eglGetCurrentContext(), EGL14.EGL_CONFIG_ID, id, 0);
                EGL14.eglChooseConfig(screen, new int[] { EGL14.EGL_CONFIG_ID, id[0], EGL14.EGL_NONE }, 0, config, 0, 1, new int[1], 0);
                EGLSurface made = EGL14.eglCreateWindowSurface(screen, config[0], surface, new int[] { EGL14.EGL_NONE }, 0);
                recorder = made == null || made == EGL14.EGL_NO_SURFACE ? null : made;
                recorded = size;
            }
            synchronized (done) {
                ready[0] = true;
                done.notifyAll();
            }
        });
        synchronized (done) {
            long until = SystemClock.uptimeMillis() + 1000;
            try {
                while (!ready[0] && SystemClock.uptimeMillis() < until) done.wait(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- The GL thread ----

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        uniforms.clear();
        recorder = null;
        copies[0] = 0;
        try {
            program = link("camera/viewfinder.frag");
            glassProgram = link("camera/glass.frag");
        } catch (IOException e) {
            Log.e(CameraEngine.TAG, "Shader", e);
            return;
        }
        GLES30.glGenTextures(3, textures, 0);
        bind(0, GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        bind(2, GLES30.GL_TEXTURE_2D);
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, MEASURE_WIDTH, MEASURE_HEIGHT);
        GLES30.glGenFramebuffers(1, measured, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, measured[0]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, textures[2], 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        lutChanged = true;
        if (texture != null) texture.release();
        texture = new SurfaceTexture(textures[0]);
        texture.setOnFrameAvailableListener(from -> requestRender());
        SurfaceTexture made = texture;
        main.post(() -> listener.onTexture(made));
    }

    private int link(String fragments) throws IOException {
        int made = GLES30.glCreateProgram();
        GLES30.glAttachShader(made, compile(GLES30.GL_VERTEX_SHADER, "camera/viewfinder.vert"));
        GLES30.glAttachShader(made, compile(GLES30.GL_FRAGMENT_SHADER, fragments));
        GLES30.glLinkProgram(made);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(made, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IOException(fragments + ": " + GLES30.glGetProgramInfoLog(made));
        return made;
    }

    private int compile(int type, String asset) throws IOException {
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        try (InputStream in = getContext().getAssets().open(asset)) {
            byte[] buffer = new byte[8192];
            for (int count; (count = in.read(buffer)) > 0; ) source.write(buffer, 0, count);
        }
        int shader = GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader, new String(source.toByteArray(), StandardCharsets.UTF_8));
        GLES30.glCompileShader(shader);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IOException(asset + ": " + GLES30.glGetShaderInfoLog(shader));
        return shader;
    }

    private void bind(int index, int target) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + index);
        GLES30.glBindTexture(target, textures[index]);
        smooth(target);
    }

    private static void smooth(int target) {
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
        this.width = width;
        this.height = height;
        if (copies[0] != 0) {
            GLES30.glDeleteTextures(2, copies, 0);
            GLES30.glDeleteFramebuffers(2, copied, 0);
        }
        GLES30.glGenTextures(2, copies, 0);
        GLES30.glGenFramebuffers(2, copied, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
        for (int i = 0; i < 2; i++) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, copies[i]);
            smooth(GLES30.GL_TEXTURE_2D);
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, Math.max(1, width / GLASS_SCALE), Math.max(1, height / GLASS_SCALE));
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, copied[i]);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, copies[i], 0);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
    }

    @Override public void onDrawFrame(GL10 gl) {
        GLES30.glClearColor(0, 0, 0, 1);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        if (texture == null) return;
        long before = texture.getTimestamp();
        texture.updateTexImage();
        long time = texture.getTimestamp();
        if (time == 0) { // nothing came yet
            drawGlass(() -> { });
            return;
        }
        texture.getTransformMatrix(toFrame);
        loadLut();
        Settings now = settings;
        if (time != before && recorder != null) drawForRecorder(time);
        float[] at = place(width, height);
        // The camera's picture stands upright for the device held in its usual way: turn it along with the screen.
        int turned = display;
        float[] rect = clip(at[0], at[1], at[2], at[3]);
        float[] turn = turned == Surface.ROTATION_90 ? new float[] { 0, 1, -1, 0 } : turned == Surface.ROTATION_270 ? new float[] { 0, -1, 1, 0 }
                : turned == Surface.ROTATION_180 ? new float[] { -1, 0, 0, -1 } : new float[] { 1, 0, 0, 1 };
        GLES30.glViewport(0, 0, width, height);
        draw(now, true, now.lut, rect, turn, toFrame);
        drawGlass(() -> draw(now, false, now.lut, rect, turn, toFrame));
        if (time != before && SystemClock.uptimeMillis() - lastMeasured >= MEASURE_EVERY_MS) measure(now);
    }

    /** A rectangle of the screen as the shaders take it. */
    private float[] clip(float left, float top, float right, float bottom) {
        return new float[] { left / width * 2 - 1, 1 - bottom / height * 2, right / width * 2 - 1, 1 - top / height * 2 };
    }

    /** @param picture draws what is behind the glass */
    private void drawGlass(Runnable picture) {
        float[] pieces = glass;
        if (pieces.length == 0) return;
        GLES30.glViewport(0, 0, Math.max(1, width / GLASS_SCALE), Math.max(1, height / GLASS_SCALE));
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, copied[0]);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        picture.run();

        GLES30.glUseProgram(glassProgram);
        GLES30.glUniform1i(at(glassProgram, "behind"), 2);
        GLES30.glUniform2f(at(glassProgram, "screen"), width, height);
        GLES30.glUniform1f(at(glassProgram, "dp"), density);
        GLES30.glUniform4f(at(glassProgram, "turn"), 1, 0, 0, 1);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, copies[0]);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, copied[1]);
        GLES30.glUniform1f(at(glassProgram, "soften"), GLASS_BLUR_DP * density / height);
        GLES30.glUniform4f(at(glassProgram, "rect"), -1, -1, 1, 1);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, copies[1]);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, width, height);
        GLES30.glUniform1f(at(glassProgram, "soften"), 0);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE);
        for (int i = 0; i + GLASS <= pieces.length; i += GLASS) {
            float left = pieces[i];
            float top = pieces[i + 1];
            float right = pieces[i + 2];
            float bottom = pieces[i + 3];
            GLES30.glUniform4fv(at(glassProgram, "rect"), 1, clip(left - 1, top - 1, right + 1, bottom + 1), 0);
            GLES30.glUniform4f(at(glassProgram, "box"), (left + right) / 2, height - (top + bottom) / 2, (right - left) / 2, (bottom - top) / 2);
            GLES30.glUniform1f(at(glassProgram, "corner"), Math.min(pieces[i + 4], Math.min(right - left, bottom - top) / 2));
            GLES30.glUniform1f(at(glassProgram, "dark"), pieces[i + 5]);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        }
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    private void draw(Settings now, boolean aids, boolean withLut, float[] rect, float[] turn, float[] matrix) {
        GLES30.glUseProgram(program);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0]);
        GLES30.glUniform1i(at("frame"), 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, textures[1]);
        GLES30.glUniform1i(at("lut"), 1);
        Lut table = lut;
        GLES30.glUniform1f(at("lutSide"), withLut && table != null ? table.side : 0);
        GLES30.glUniform4fv(at("rect"), 1, rect, 0);
        GLES30.glUniform4fv(at("turn"), 1, turn, 0);
        GLES30.glUniformMatrix4fv(at("toFrame"), 1, false, matrix, 0);
        GLES30.glUniform2f(at("texel"), 1f / frame.getWidth(), 1f / frame.getHeight());
        GLES30.glUniform1f(at("zebra"), aids && now.zebra ? now.zebraLevel / 100f : 0);
        GLES30.glUniform1f(at("stripe"), stripe);
        int color = PEAKING[now.peakingColor];
        GLES30.glUniform4f(at("peaking"), (color >> 16 & 0xFF) / 255f, (color >> 8 & 0xFF) / 255f, (color & 0xFF) / 255f, aids && now.peaking ? 1 : 0);
        GLES30.glUniform1i(at("falseColor"), aids && now.falseColor ? 1 : 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private int at(String name) {
        return at(program, name);
    }

    private int at(int program, String name) {
        return uniforms.computeIfAbsent(program + name, each -> GLES30.glGetUniformLocation(program, name));
    }

    private void loadLut() {
        if (!lutChanged) return;
        lutChanged = false;
        Lut table = lut;
        bind(1, GLES30.GL_TEXTURE_3D);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE);
        if (table == null) return;
        ByteBuffer colors = ByteBuffer.allocateDirect(table.colors.length);
        colors.put(table.colors).rewind();
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8, table.side, table.side, table.side, 0,
                GLES30.GL_RGB, GLES30.GL_UNSIGNED_BYTE, colors);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4);
    }

    /** As the sensor sees it, neither turned nor mirrored: the file says which way is up, as without a LUT. */
    private void drawForRecorder(long time) {
        EGLDisplay screen = EGL14.eglGetCurrentDisplay();
        EGLContext context = EGL14.eglGetCurrentContext();
        EGLSurface shown = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
        if (!EGL14.eglMakeCurrent(screen, recorder, recorder, context)) {
            Log.w(CameraEngine.TAG, "Recorder's surface: " + EGL14.eglGetError());
            return;
        }
        GLES30.glViewport(0, 0, recorded.getWidth(), recorded.getHeight());
        draw(settings, false, true, new float[] { -1, -1, 1, 1 }, new float[] { 1, 0, 0, 1 },
                new float[] { 1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1 });
        // The recorder's clock stands still while the device sleeps; most cameras' doesn't.
        long uptime = System.nanoTime();
        long elapsed = SystemClock.elapsedRealtimeNanos();
        if (Math.abs(elapsed - time) < Math.abs(uptime - time)) time -= elapsed - uptime;
        EGLExt.eglPresentationTimeANDROID(screen, recorder, time);
        EGL14.eglSwapBuffers(screen, recorder);
        EGL14.eglMakeCurrent(screen, shown, shown, context);
    }

    private void measure(Settings now) {
        lastMeasured = SystemClock.uptimeMillis();
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, measured[0]);
        GLES30.glViewport(0, 0, MEASURE_WIDTH, MEASURE_HEIGHT);
        draw(now, false, false, new float[] { -1, -1, 1, 1 }, new float[] { 1, 0, 0, 1 }, toFrame);
        pixels.rewind();
        GLES30.glReadPixels(0, 0, MEASURE_WIDTH, MEASURE_HEIGHT, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        int[] bins = new int[3 * BINS];
        long[] sums = new long[3];
        for (int i = 0; i < MEASURE_WIDTH * MEASURE_HEIGHT; i++) {
            for (int c = 0; c < 3; c++) {
                int value = pixels.get(i * 4 + c) & 0xFF;
                bins[c * BINS + value * BINS / 256]++;
                sums[c] += value;
            }
        }
        float brightness = (sums[0] * 0.2126f + sums[1] * 0.7152f + sums[2] * 0.0722f) / (255f * MEASURE_WIDTH * MEASURE_HEIGHT);
        main.post(() -> listener.onMeasured(bins, brightness));
    }
}
