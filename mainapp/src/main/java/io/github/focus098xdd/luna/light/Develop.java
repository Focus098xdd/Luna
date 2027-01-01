package io.github.focus098xdd.luna.light;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.opengl.GLES30;
import android.opengl.GLUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Draws a photo with its edit on the GPU (assets/light/develop.frag). Only on a GL thread. */
final class Develop {
    /** How to draw it: an {@link Edit} in the form the shader wants. Never changed once made. */
    static final class Look {
        final float[] whole;
        final float[] local = new float[Adjust.COUNT * Edit.MAX_MASKS];
        final float[] inverted = new float[Edit.MAX_MASKS];
        final float[] toPhoto;
        /** Width / height. */
        final float ratio;
        /** The mask shown in red, or -1. */
        final int shown;

        /** @param whole the whole frame, while cropping */
        Look(Edit edit, float photoRatio, boolean whole, int shown) {
            this.whole = Adjust.forShader(edit.values);
            for (int i = 0; i < edit.masks.size(); i++) {
                Edit.Mask mask = edit.masks.get(i);
                System.arraycopy(Adjust.forShader(mask.values), 0, local, i * Adjust.COUNT, Adjust.COUNT);
                inverted[i] = mask.inverted ? 1 : 0;
            }
            toPhoto = edit.geometry.toPhoto(photoRatio, whole);
            ratio = whole ? edit.geometry.frameRatio(photoRatio) : edit.geometry.ratio(photoRatio);
            this.shown = shown;
        }
    }

    private static final int SOFT_SIDE = 256;
    /** {@link #render} draws a large picture in strips of about this many pixels. */
    private static final int STRIP = 2_000_000;
    /** The detail sliders work on pixels of a photo this long, whatever its size. */
    private static final float DETAIL_SIDE = 2048f;

    private final int program;
    private final Map<String, Integer> uniforms = new HashMap<>();
    private final int[] textures = new int[3]; // photo, soft, masks
    private float photoWidth = 1;
    private float photoHeight = 1;

    Develop(Context context) throws IOException {
        program = link(context, "light/develop.frag", "");
        GLES30.glGenTextures(3, textures, 0);
        setMasks(null);
    }

    /** @param defines lines to put after the fragment shader's first, its version */
    static int link(Context context, String fragments, String defines) throws IOException {
        int program = GLES30.glCreateProgram();
        GLES30.glAttachShader(program, compile(context, GLES30.GL_VERTEX_SHADER, "light/develop.vert", ""));
        GLES30.glAttachShader(program, compile(context, GLES30.GL_FRAGMENT_SHADER, fragments, defines));
        GLES30.glLinkProgram(program);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IOException(fragments + ": " + GLES30.glGetProgramInfoLog(program));
        return program;
    }

    private static int compile(Context context, int type, String asset, String defines) throws IOException {
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        try (InputStream in = context.getAssets().open(asset)) {
            byte[] buffer = new byte[8192];
            for (int count; (count = in.read(buffer)) > 0; ) source.write(buffer, 0, count);
        }
        int shader = GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader, new String(source.toByteArray(), StandardCharsets.UTF_8).replaceFirst("\n", "\n" + defines));
        GLES30.glCompileShader(shader);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IOException(asset + ": " + GLES30.glGetShaderInfoLog(shader));
        return shader;
    }

    static int maxSide() {
        int[] max = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, max, 0);
        return max[0];
    }

    void setPhoto(Bitmap photo) {
        photoWidth = photo.getWidth();
        photoHeight = photo.getHeight();
        bind(0);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, photo, 0);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        Bitmap soft = soft(photo);
        bind(1);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, soft, 0);
        soft.recycle();
    }

    private static Bitmap soft(Bitmap photo) {
        float scale = SOFT_SIDE / (float) Math.max(photo.getWidth(), photo.getHeight());
        Bitmap small = small(photo, Math.max(1, Math.round(photo.getWidth() * scale)), Math.max(1, Math.round(photo.getHeight() * scale)));
        int width = small.getWidth();
        int height = small.getHeight();
        int[] pixels = new int[width * height];
        small.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < 3; i++) { // three box blurs are close to a round one
            pixels = blurAcross(pixels, width, height, 4);
            pixels = blurAcross(pixels, height, width, 4);
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    }

    /** Halves first, so that every pixel counts. */
    static Bitmap small(Bitmap photo, int width, int height) {
        Bitmap from = photo;
        while (from.getWidth() / 2 >= width && from.getHeight() / 2 >= height && from.getWidth() > 1 && from.getHeight() > 1) {
            Bitmap half = Bitmap.createScaledBitmap(from, from.getWidth() / 2, from.getHeight() / 2, true);
            if (from != photo) from.recycle();
            from = half;
        }
        Bitmap result = Bitmap.createScaledBitmap(from, width, height, true);
        return result == photo ? photo.copy(Bitmap.Config.ARGB_8888, false) : result;
    }

    /** Blurs along the rows and turns the picture on its side. */
    private static int[] blurAcross(int[] in, int width, int height, int radius) {
        int[] out = new int[in.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = 0, g = 0, b = 0;
                for (int i = -radius; i <= radius; i++) {
                    int pixel = in[y * width + Math.max(0, Math.min(width - 1, x + i))];
                    r += pixel >> 16 & 0xFF;
                    g += pixel >> 8 & 0xFF;
                    b += pixel & 0xFF;
                }
                int count = 2 * radius + 1;
                out[x * height + y] = 0xFF000000 | (r / count) << 16 | (g / count) << 8 | (b / count);
            }
        }
        return out;
    }

    /** @param masks {@link MaskMath#FINE} squared pixels with one mask per byte, or null for none */
    void setMasks(ByteBuffer masks) {
        bind(2);
        int side = masks == null ? 1 : MaskMath.FINE;
        ByteBuffer pixels = masks == null ? ByteBuffer.allocateDirect(4) : masks;
        pixels.rewind();
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, side, side, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels);
    }

    private void bind(int index) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + index);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[index]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    /** Draws into the rectangle (left, top, right, bottom in clip space) of what is bound now. */
    void draw(Look look, float left, float top, float right, float bottom) {
        GLES30.glUseProgram(program);
        String[] names = { "photo", "soft", "masks" };
        for (int i = 0; i < 3; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[i]);
            GLES30.glUniform1i(at(names[i]), i);
        }
        float[] m = look.toPhoto;
        GLES30.glUniform3f(at("toPhotoX"), m[0], m[1], m[2]);
        GLES30.glUniform3f(at("toPhotoY"), m[3], m[4], m[5]);
        float longest = Math.max(photoWidth, photoHeight);
        GLES30.glUniform2f(at("texel"), longest / photoWidth / DETAIL_SIDE, longest / photoHeight / DETAIL_SIDE);
        GLES30.glUniform2f(at("size"), Math.min(1, look.ratio), Math.min(1, 1 / look.ratio));
        GLES30.glUniform1fv(at("whole"), look.whole.length, look.whole, 0);
        GLES30.glUniform1fv(at("local"), look.local.length, look.local, 0);
        GLES30.glUniform4fv(at("inverted"), 1, look.inverted, 0);
        GLES30.glUniform1i(at("shown"), look.shown);
        GLES30.glUniform4f(at("rect"), left, top, right, bottom);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private int at(String name) {
        return uniforms.computeIfAbsent(name, each -> GLES30.glGetUniformLocation(program, each));
    }

    /** Draws it into a new bitmap; null if the GPU can't. */
    Bitmap render(Look look, int width, int height) {
        int rows = Math.min(height, Math.max(2, STRIP / width & ~1)); // even: the GPU works on 2 x 2 pixels
        int[] texture = new int[1];
        int[] target = new int[1];
        int[] viewport = new int[4];
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, viewport, 0);
        GLES30.glGenTextures(1, texture, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture[0]);
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, width, rows);
        GLES30.glGenFramebuffers(1, target, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target[0]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture[0], 0);
        Bitmap result = null;
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            Bitmap strip = Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888);
            ByteBuffer pixels = ByteBuffer.allocateDirect(width * rows * 4).order(ByteOrder.nativeOrder());
            for (int top = 0; top < height && result != null; top += rows) {
                GLES30.glViewport(0, -top, width, height);
                draw(look, -1, -1, 1, 1); // upside down, as GL's rows start at the bottom and a bitmap's at the top
                pixels.rewind(); // OpenGL writes from the buffer's position on
                GLES30.glReadPixels(0, 0, width, rows, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels);
                if (GLES30.glGetError() == GLES30.GL_NO_ERROR) {
                    strip.copyPixelsFromBuffer(pixels);
                    canvas.drawBitmap(strip, 0, top, null);
                } else {
                    result.recycle();
                    result = null;
                }
            }
            strip.recycle();
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(1, target, 0);
        GLES30.glDeleteTextures(1, texture, 0);
        GLES30.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        return result;
    }
}
