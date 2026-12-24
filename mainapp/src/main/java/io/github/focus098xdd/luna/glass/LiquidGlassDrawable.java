package io.github.focus098xdd.luna.glass;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;
import androidx.annotation.RequiresApi;

/**
 * One Liquid Glass surface (see {@link LiquidGlass}): a rounded rectangle showing its
 * {@link LiquidGlass.Backdrop}, displaced near the rim (with a slight colour split),
 * saturated, frosted and lit by inset glows and shadows (see {@link #SHADER}). It follows its view's position on screen every frame, so what is "behind" it
 * stays put while it moves. Draws {@code fallback} instead when glass is not active.
 */
final class LiquidGlassDrawable extends Drawable {
    /**
     * AGSL, after a CSS glass surface: {@code background: hsl(0 0% 0% / .1)} (the frost, as
     * {@code tint}), {@code backdrop-filter: url(#glass-filter) saturate(1.2)} (an SVG
     * displacement map bending the content at the edges, red / green / blue displaced
     * 180 / 170 / 160) and the inset box-shadows {@code 0 0 2px 1px white/.35},
     * {@code 0 0 10px 4px white/.15} and {@code 0 4px 16px}, {@code 0 8px 24px},
     * {@code 0 6px 56px #11111a/.05}. CSS px are dp ({@code px} = density). Lengths in pixels.
     */
    private static final String SHADER = ""
            + "uniform shader backdrop;\n"
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float2 origin;\n"
            + "uniform half4 tint;\n"
            + "uniform half4 veil;\n"
            + "uniform half3 ambient;\n"
            + "uniform float bezel;\n"
            + "uniform float refraction;\n"
            + "uniform float px;\n"
            + "float box(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            // CSS inset shadow coverage at depth t inside its (offset) shape: spread, then blur.
            + "float insetShadow(float t, float spread, float blur) {\n"
            + "  return 1.0 - smoothstep(spread - blur * 0.5, spread + blur * 0.5, t);\n"
            + "}\n"
            + "half4 main(float2 coord) {\n"
            + "  float2 h = size * 0.5;\n"
            + "  float2 p = coord - h;\n"
            + "  float d = box(p, h, radius);\n"
            + "  if (d > 1.0) return half4(0.0);\n"
            + "  float2 n = float2(box(p + float2(1.0, 0.0), h, radius) - box(p - float2(1.0, 0.0), h, radius),\n"
            + "                    box(p + float2(0.0, 1.0), h, radius) - box(p - float2(0.0, 1.0), h, radius));\n"
            + "  float len = length(n);\n"
            + "  n = len > 0.0001 ? n / len : float2(0.0);\n"
            // Displacement: strongest at the rim, fading over the bezel.
            + "  float edge = clamp(1.0 + d / bezel, 0.0, 1.0);\n"
            + "  float2 base = origin + coord;\n"
            + "  float2 shift = -n * refraction * edge * edge;\n"
            + "  half3 color = half3(backdrop.eval(base + shift).r,\n"
            + "                      backdrop.eval(base + shift * 0.944).g,\n"
            + "                      backdrop.eval(base + shift * 0.889).b);\n"
            + "  color = mix(color, veil.rgb, veil.a);\n"
            // saturate(1.2)
            + "  half luma = dot(color, half3(0.2126, 0.7152, 0.0722));\n"
            + "  color = clamp(mix(half3(luma), color, 1.2), 0.0, 1.0);\n"
            // Frost, leaning a little toward the colours behind.
            + "  color = mix(color, mix(tint.rgb, ambient, 0.15), tint.a);\n"
            // White inner glows.
            + "  float t = -d;\n"
            + "  color = mix(color, half3(1.0), 0.35 * insetShadow(t, 1.0 * px, 2.0 * px));\n"
            + "  color = mix(color, half3(1.0), 0.15 * insetShadow(t, 4.0 * px, 10.0 * px));\n"
            // Faint dark inner shadows, offset down so they gather along the top edge.
            + "  half3 ink = half3(0.067, 0.067, 0.102);\n"
            + "  color = mix(color, ink, 0.051 * insetShadow(-box(p - float2(0.0, 4.0 * px), h, radius), 0.0, 16.0 * px));\n"
            + "  color = mix(color, ink, 0.051 * insetShadow(-box(p - float2(0.0, 8.0 * px), h, radius), 0.0, 24.0 * px));\n"
            + "  color = mix(color, ink, 0.051 * insetShadow(-box(p - float2(0.0, 6.0 * px), h, radius), 0.0, 56.0 * px));\n"
            + "  float alpha = clamp(0.5 - d, 0.0, 1.0);\n"
            + "  return half4(color * alpha, alpha);\n"
            + "}\n";

    private static final float MAX_BEZEL_DP = 26f;

    private final View host;
    private final Drawable fallback;
    private final float radiusPx;
    private final int tint;
    private final LiquidGlass.Backdrop backdrop;
    private final int veil;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] location = new int[2];
    private final int[] lastLocation = { Integer.MIN_VALUE, Integer.MIN_VALUE };
    /** Redraws when the view moved since the last frame (animations, scrolling). */
    private final ViewTreeObserver.OnPreDrawListener moveWatcher;
    private Object shader;
    private int shaderVersion = -1;
    private boolean watching;
    private int alpha = 255;

    /** Glass for host, sampling backdrop under veil, tinted with tint; fallback draws when glass is off. */
    LiquidGlassDrawable(View host, Drawable fallback, float radiusPx, int tint,
                        LiquidGlass.Backdrop backdrop, int veil) {
        this.host = host;
        this.fallback = fallback;
        this.radiusPx = radiusPx;
        this.tint = tint;
        this.backdrop = backdrop;
        this.veil = veil;
        moveWatcher = () -> {
            host.getLocationOnScreen(location);
            if (location[0] != lastLocation[0] || location[1] != lastLocation[1]) invalidateSelf();
            return true;
        };
        host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                watch(true);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                watch(false);
            }
        });
        if (host.isAttachedToWindow()) watch(true);
    }

    /** Starts or stops redrawing when the host moves on screen. */
    private void watch(boolean on) {
        if (on == watching) return;
        watching = on;
        if (on) {
            host.getViewTreeObserver().addOnPreDrawListener(moveWatcher);
        } else {
            host.getViewTreeObserver().removeOnPreDrawListener(moveWatcher);
        }
    }

    /** True when glass can be drawn (Android 13+, switch on, backdrop ready, hardware canvas). */
    private boolean isActive(Canvas canvas) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backdrop.bitmap() != null
                && LiquidGlass.isEnabled(host.getContext())
                && (canvas == null || canvas.isHardwareAccelerated());
    }

    /** Draws the glass, or the fallback background when glass is not active. */
    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (!isActive(canvas) || bounds.isEmpty()) {
            if (fallback != null) {
                fallback.setBounds(bounds);
                fallback.draw(canvas);
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) drawGlass(canvas, bounds);
    }

    /** Sets the shader's uniforms for this surface and fills its bounds with it. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU) // RuntimeShader; only called on Android 13+
    private void drawGlass(Canvas canvas, Rect bounds) {
        host.getLocationOnScreen(location);
        lastLocation[0] = location[0];
        lastLocation[1] = location[1];
        RuntimeShader glass = shader();
        float width = bounds.width();
        float height = bounds.height();
        // The bent rim: proportional on small surfaces, capped so big panels don't warp.
        float density = host.getResources().getDisplayMetrics().density;
        float bezel = Math.max(1f, Math.min(Math.min(width, height) * 0.28f, MAX_BEZEL_DP * density));
        int ambient = backdrop.ambient();
        glass.setFloatUniform("size", width, height);
        glass.setFloatUniform("radius", Math.min(radiusPx, Math.min(width, height) / 2f));
        glass.setFloatUniform("origin", location[0] + bounds.left, location[1] + bounds.top);
        glass.setFloatUniform("tint", Color.red(tint) / 255f, Color.green(tint) / 255f,
                Color.blue(tint) / 255f, Color.alpha(tint) / 255f);
        glass.setFloatUniform("veil", Color.red(veil) / 255f, Color.green(veil) / 255f,
                Color.blue(veil) / 255f, Color.alpha(veil) / 255f);
        glass.setFloatUniform("ambient", Color.red(ambient) / 255f, Color.green(ambient) / 255f,
                Color.blue(ambient) / 255f);
        glass.setFloatUniform("bezel", bezel);
        glass.setFloatUniform("refraction", bezel * 0.55f);
        glass.setFloatUniform("px", density);
        int save = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        paint.setShader(glass);
        paint.setAlpha(alpha);
        canvas.drawRect(0, 0, width, height, paint);
        canvas.restoreToCount(save);
    }

    /** The shader, with the backdrop picture rebound whenever it changed. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private RuntimeShader shader() {
        if (shader == null) shader = new RuntimeShader(SHADER);
        RuntimeShader glass = (RuntimeShader) shader;
        if (backdrop.version() != shaderVersion) {
            Bitmap bitmap = backdrop.bitmap();
            BitmapShader picture = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            picture.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            picture.setLocalMatrix(backdrop.matrix());
            glass.setInputShader("backdrop", picture);
            shaderVersion = backdrop.version();
        }
        return glass;
    }

    /** The surface opacity, 0 to 255. */
    @Override public int getAlpha() {
        return alpha;
    }

    /** Sets the surface opacity (also on the fallback). */
    @Override public void setAlpha(int alpha) {
        this.alpha = alpha;
        if (fallback != null) fallback.setAlpha(alpha);
        invalidateSelf();
    }

    /** Passes a colour filter to the fallback (the shader ignores it). */
    @Override public void setColorFilter(ColorFilter colorFilter) {
        if (fallback != null) fallback.setColorFilter(colorFilter);
    }

    /** Always translucent. */
    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    /** A rounded-rect outline for clipping, without a shadow. */
    @Override public void getOutline(Outline outline) {
        Rect bounds = getBounds();
        float radius = Math.min(radiusPx, Math.min(bounds.width(), bounds.height()) / 2f);
        outline.setRoundRect(bounds, radius);
        outline.setAlpha(0f); // see-through: no solid shadow under it
    }

    /** Keeps the fallback the same size. */
    @Override protected void onBoundsChange(Rect bounds) {
        if (fallback != null) fallback.setBounds(bounds);
    }

    /** Uses the fallback's padding. */
    @Override public boolean getPadding(Rect padding) {
        return fallback != null && fallback.getPadding(padding);
    }
}
