package io.github.focus098xdd.luna.light;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.util.Half;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * Makes a picture two or four times as large and draws in the detail it most likely had: Real-ESRGAN's small model for
 * any photo (assets/light/upscale.weights, made by tools/upscale_weights.py). It is 34 layers of the same step, so it runs
 * as shaders, tile by tile: on the Edge 50 a tile takes 1 s, where ONNX Runtime took 3 s on the processor and on the GPU.
 */
final class Upscaler {
    /** The largest result in pixels: a 12 megapixel photo at twice the size, about 200 MB. */
    private static final long MOST = 51_000_000;
    /** How many pixels the model sees at once, each way. */
    private static final int TILE = 256;
    /** So much of a tile is thrown away on each side: near its edge the model doesn't see enough. */
    private static final int EDGE = 16;
    private static final int KEPT = TILE - 2 * EDGE;

    private static final int LAYERS = 34;
    /** A layer's results are drawn 16 at a time (four colours of four pixels), each in nine steps that add up. */
    private static final int AT_ONCE = 16;
    private static final int NEIGHBOURS = 9;
    /** Bytes of upscale_step.frag's Step: 64 matrices, 16 slopes and the neighbour. */
    private static final int STEP = 64 * 64 + 16 * 16 + 16;

    interface Progress {
        /** @return false to stop */
        boolean goOn(int done, int all);
    }

    private Upscaler() { }

    static boolean fits(int width, int height, int by) {
        return (long) width * by * height * by <= MOST;
    }

    /** How many numbers each pixel has after this layer; -1 is the photo itself. */
    private static int numbers(int layer) {
        return layer < 0 ? 4 : layer < LAYERS - 1 ? 64 : 48;
    }

    /** How many numbers the weights file has. */
    static int weights() {
        int count = 0;
        for (int layer = 0; layer < LAYERS; layer++) {
            count += numbers(layer - 1) + numbers(layer) * (1 + NEIGHBOURS * numbers(layer - 1));
        }
        return count;
    }

    /**
     * Takes seconds to minutes, on any thread that has no GL context.
     *
     * @param by 2 or 4
     * @return null if {@code progress} stopped it
     */
    static Bitmap enlarge(Context context, Bitmap picture, int by, Progress progress) throws IOException {
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        EGL14.eglInitialize(display, null, 0, null, 0);
        int[] wanted = { EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE };
        EGLConfig[] config = new EGLConfig[1];
        EGL14.eglChooseConfig(display, wanted, 0, config, 0, 1, new int[1], 0);
        EGLContext gl = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT, new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE }, 0);
        EGLSurface nowhere = EGL14.eglCreatePbufferSurface(display, config[0], new int[] { EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE }, 0);
        try {
            if (!EGL14.eglMakeCurrent(display, nowhere, nowhere, gl)) throw new IOException("EGL: " + EGL14.eglGetError());
            return new Run(context, by).enlarge(picture, progress);
        } finally { // everything made with it goes as well
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, nowhere);
            EGL14.eglDestroyContext(display, gl);
            EGL14.eglReleaseThread();
        }
    }

    /** The model on the GPU. */
    private static final class Run {
        private final int by;
        private final int first;
        private final int middle;
        private final int join;
        /** The layers' results take turns in the first two; then the tile, and the large tile. */
        private final int[] textures = new int[4];
        /** To draw into the first two textures, 16 numbers at a time, and into the large tile. */
        private final int[] frames = new int[9];
        private final int[] steps = new int[1];
        private final int stride;
        private final float[][] bias = new float[LAYERS * 4][];

        Run(Context context, int by) throws IOException {
            this.by = by;
            first = program(context, "light/upscale_step.frag", "#define SLICES 1\n");
            middle = program(context, "light/upscale_step.frag", "#define SLICES 16\n");
            join = program(context, "light/upscale_join.frag", "");
            GLES30.glUniform1i(GLES30.glGetUniformLocation(join, "photo"), 1); // the others read from 0
            GLES30.glUniform1i(GLES30.glGetUniformLocation(join, "by"), by);

            GLES30.glGenTextures(4, textures, 0);
            GLES30.glGenFramebuffers(9, frames, 0);
            for (int i = 0; i < 3; i++) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, textures[i]);
                GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, 1, i < 2 ? GLES30.GL_RGBA16F : GLES30.GL_RGBA8, TILE, TILE, i < 2 ? 16 : 1);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
            }
            int[] outputs = { GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1, GLES30.GL_COLOR_ATTACHMENT2, GLES30.GL_COLOR_ATTACHMENT3 };
            for (int i = 0; i < 8; i++) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frames[i]);
                for (int j = 0; j < 4; j++) GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, outputs[j], textures[i / 4], 0, i % 4 * 4 + j);
                GLES30.glDrawBuffers(4, outputs, 0);
                check();
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[3]);
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, TILE * by, TILE * by);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frames[8]);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, textures[3], 0);
            check();

            int[] align = new int[1];
            GLES30.glGetIntegerv(GLES30.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT, align, 0);
            stride = (STEP + align[0] - 1) / align[0] * align[0];
            ByteBuffer all = read(context);
            GLES30.glGenBuffers(1, steps, 0);
            GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, steps[0]);
            GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, all.capacity(), all, GLES30.GL_STATIC_DRAW);
        }

        private static int program(Context context, String fragments, String defines) throws IOException {
            int program = Develop.link(context, fragments, defines);
            GLES30.glUseProgram(program);
            GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "rect"), -1, -1, 1, 1);
            return program;
        }

        private static void check() throws IOException {
            int state = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER);
            if (state != GLES30.GL_FRAMEBUFFER_COMPLETE) throw new IOException("This GPU can't draw it: " + state);
        }

        /** The weights as the steps want them, one after the other; keeps the {@link #bias}. */
        private ByteBuffer read(Context context) throws IOException {
            ByteArrayOutputStream file = new ByteArrayOutputStream(weights() * 2);
            try (InputStream in = context.getAssets().open("light/upscale.weights")) {
                byte[] buffer = new byte[1 << 16];
                for (int count; (count = in.read(buffer)) > 0; ) file.write(buffer, 0, count);
            }
            ShortBuffer from = ByteBuffer.wrap(file.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int count = 0;
            for (int layer = 0; layer < LAYERS; layer++) count += numbers(layer) / AT_ONCE * NEIGHBOURS;
            ByteBuffer to = ByteBuffer.allocateDirect(count * stride).order(ByteOrder.nativeOrder());
            int step = 0;
            for (int layer = 0; layer < LAYERS; layer++) {
                float[] slope = floats(from, numbers(layer - 1));
                for (int group = 0; group < numbers(layer) / AT_ONCE; group++) {
                    bias[layer * 4 + group] = floats(from, AT_ONCE);
                    for (int i = 0; i < NEIGHBOURS; i++) {
                        to.position(step++ * stride);
                        for (float each : floats(from, numbers(layer - 1) * AT_ONCE)) to.putFloat(each);
                        for (float each : slope) to.putFloat(each);
                        to.putInt(i % 3 - 1).putInt(i / 3 - 1);
                    }
                }
            }
            to.rewind();
            return to;
        }

        @SuppressLint("HalfFloat") // this is where they become floats
        private static float[] floats(ShortBuffer from, int count) {
            float[] floats = new float[count];
            for (int i = 0; i < count; i++) floats[i] = Half.toFloat(from.get());
            return floats;
        }

        Bitmap enlarge(Bitmap picture, Progress progress) throws IOException {
            int width = picture.getWidth();
            int height = picture.getHeight();
            int across = (width + KEPT - 1) / KEPT;
            int down = (height + KEPT - 1) / KEPT;
            Bitmap large = Bitmap.createBitmap(width * by, height * by, Bitmap.Config.ARGB_8888);
            Canvas whole = new Canvas(large);
            Bitmap tile = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888);
            Canvas cut = new Canvas(tile);
            BitmapShader source = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); // outside, its edge goes on
            Matrix move = new Matrix();
            Paint paint = new Paint();
            ByteBuffer pixels = ByteBuffer.allocateDirect(TILE * by * TILE * by * 4).order(ByteOrder.nativeOrder());
            for (int i = 0; i < across * down; i++) {
                if (!progress.goOn(i, across * down)) {
                    large.recycle();
                    return null;
                }
                int left = i % across * KEPT;
                int top = i / across * KEPT;
                move.setTranslate(EDGE - left, EDGE - top);
                source.setLocalMatrix(move);
                paint.setShader(source);
                cut.drawPaint(paint);
                pixels.clear();
                tile.copyPixelsToBuffer(pixels);
                draw(pixels.rewind());

                int partWidth = Math.min(KEPT, width - left) * by;
                int partHeight = Math.min(KEPT, height - top) * by;
                GLES30.glReadPixels(EDGE * by, EDGE * by, partWidth, partHeight, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels.rewind());
                int error = GLES30.glGetError();
                if (error != GLES30.GL_NO_ERROR) throw new IOException("GPU: " + error);
                Bitmap part = Bitmap.createBitmap(partWidth, partHeight, Bitmap.Config.ARGB_8888);
                part.copyPixelsFromBuffer(pixels.rewind());
                whole.drawBitmap(part, left * by, top * by, null);
                part.recycle();
            }
            return large;
        }

        /** Makes the large tile, and leaves it ready to be read. */
        private void draw(java.nio.Buffer tile) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, textures[2]);
            GLES30.glTexSubImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, 0, TILE, TILE, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, tile);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glViewport(0, 0, TILE, TILE);
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE);
            int step = 0;
            for (int layer = 0; layer < LAYERS; layer++) {
                GLES30.glUseProgram(layer == 0 ? first : middle);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, textures[layer == 0 ? 2 : (layer + 1) % 2]);
                for (int group = 0; group < numbers(layer) / AT_ONCE; group++) {
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frames[layer % 2 * 4 + group]);
                    for (int i = 0; i < 4; i++) GLES30.glClearBufferfv(GLES30.GL_COLOR, i, bias[layer * 4 + group], i * 4);
                    for (int i = 0; i < NEIGHBOURS; i++) {
                        GLES30.glBindBufferRange(GLES30.GL_UNIFORM_BUFFER, 0, steps[0], step++ * stride, STEP);
                        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
                    }
                }
                GLES30.glFinish(); // with more than a layer waiting, the screen and the Cancel button don't get their turn
            }
            GLES30.glDisable(GLES30.GL_BLEND);
            GLES30.glUseProgram(join);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, textures[(LAYERS - 1) % 2]);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frames[8]);
            GLES30.glViewport(0, 0, TILE * by, TILE * by);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        }
    }
}
