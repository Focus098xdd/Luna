#version 300 es
// LunaLight's develop step. Every mask adds its own slider values to the photo's, as far as it covers the pixel.
// With all sliders at 0 the photo comes out unchanged.
precision highp float;

const int COUNT = 29; // Adjust.java, in its order
const int LOCAL = 17; // these add up over the masks; the colour overlay is drawn once for each
const int EXPOSURE = 0, CONTRAST = 1, HIGHLIGHTS = 2, SHADOWS = 3, WHITES = 4, BLACKS = 5, TEMP = 6, TINT = 7,
    VIBRANCE = 8, SATURATION = 9, TEXTURE = 10, CLARITY = 11, DEHAZE = 12, VIGNETTE = 13, GRAIN = 14, SHARPEN = 15,
    NOISE = 16, CURVE = 17, SHADOW_HUE = 22, SHADOW_TONE = 23, HIGHLIGHT_HUE = 24, HIGHLIGHT_TONE = 25, FADE = 26,
    COLOR_HUE = 27, COLOR_TONE = 28;

uniform sampler2D photo;
uniform sampler2D soft;    // a small, blurred copy: how bright the surroundings are
uniform sampler2D masks;   // one mask per channel
uniform vec3 toPhotoX;     // Geometry.toPhoto
uniform vec3 toPhotoY;
uniform vec2 texel;        // one pixel of a photo 2048 long, so that a preview and an export look the same
uniform vec2 size;         // the result's shape, longest side 1
uniform float whole[COUNT];
uniform float local[COUNT * 4];
uniform vec4 inverted;
uniform int shown;         // the mask to show in red, or -1

in highp vec2 at;
out vec4 color;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

float luma(vec3 c) { return dot(c, LUMA); }

vec3 toLight(vec3 c) { return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c)); }

vec3 fromLight(vec3 c) {
    c = max(c, 0.0);
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}

float noise(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1030));
    p += dot(p, p.yx + 33.33);
    return fract((p.x + p.y) * p.x);
}

float smoothNoise(vec2 p) {
    vec2 i = floor(p), f = p - i;
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(noise(i), noise(i + vec2(1, 0)), f.x), mix(noise(i + vec2(0, 1)), noise(i + vec2(1, 1)), f.x), f.y);
}

// How far a colour of full strength is from a grey as bright as it.
vec3 tone(float hue) {
    vec3 c = clamp(abs(mod(hue * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
    return c - luma(c);
}

void main() {
    vec2 uv = vec2(dot(toPhotoX, vec3(at, 1.0)), dot(toPhotoY, vec3(at, 1.0)));
    vec4 cover = texture(masks, uv);
    cover = mix(cover, 1.0 - cover, inverted);
    float v[LOCAL];
    for (int i = 0; i < LOCAL; i++) {
        float low = i == GRAIN || i == SHARPEN || i == NOISE ? 0.0 : i == EXPOSURE ? -5.0 : -1.0;
        v[i] = clamp(whole[i] + dot(cover, vec4(local[i], local[COUNT + i], local[2 * COUNT + i], local[3 * COUNT + i])),
            low, i == EXPOSURE ? 5.0 : 1.0);
    }

    vec3 c = texture(photo, uv).rgb;
    if (v[NOISE] > 0.0) { // the mean of the neighbours that look alike
        vec3 sum = c;
        float total = 1.0, range = 0.02 + 0.12 * v[NOISE];
        for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
            if (x == 0 && y == 0) continue;
            vec3 n = texture(photo, uv + vec2(x, y) * texel).rgb;
            vec3 d = (n - c) / range;
            float w = exp(-dot(d, d) - 0.15 * float(x * x + y * y));
            sum += n * w;
            total += w;
        }
        c = mix(c, sum / total, min(1.0, v[NOISE] * 1.5));
    }
    if (v[SHARPEN] > 0.0 || v[TEXTURE] != 0.0) {
        float here = luma(texture(photo, uv).rgb), near = 0.0, far = 0.0;
        for (int i = 0; i < 4; i++) {
            vec2 way = vec2(i < 2 ? 1.0 : -1.0, i % 2 == 0 ? 1.0 : -1.0);
            near += luma(texture(photo, uv + way * texel * 0.7).rgb) * 0.25;
            far += luma(texture(photo, uv + way * texel * 3.0).rgb) * 0.125
                + luma(texture(photo, uv + vec2(way.x + way.y, way.x - way.y) * texel * 2.0).rgb) * 0.125;
        }
        c += clamp(here - near, -0.12, 0.12) * v[SHARPEN] * 2.0 + clamp(here - far, -0.15, 0.15) * v[TEXTURE] * 1.2;
    }

    // White balance and exposure act on light.
    vec3 gain = exp2(vec3(0.45, 0.0, -0.45) * v[TEMP] + vec3(0.12, -0.3, 0.12) * v[TINT]);
    gain *= exp2(v[EXPOSURE]) / luma(gain);
    c = fromLight(toLight(clamp(c, 0.0, 1.0)) * gain);
    float around = luma(fromLight(toLight(texture(soft, uv).rgb) * gain));

    // Highlights and shadows go by the surroundings, so that small details keep their contrast.
    float bright = mix(around, luma(c), 0.35);
    c *= exp2(0.75 * v[HIGHLIGHTS] * smoothstep(0.35, 0.95, bright)
        + 0.85 * v[SHADOWS] * (1.0 - smoothstep(0.02, 0.55, bright)));
    float l = luma(c);
    c *= 1.0 + 0.3 * v[WHITES] * smoothstep(0.35, 1.0, l);
    c += 0.12 * v[BLACKS] * (1.0 - smoothstep(0.0, 0.45, l));

    if (v[DEHAZE] != 0.0) {
        float haze = 0.28 * v[DEHAZE] * smoothstep(0.0, 0.7, around);
        c = v[DEHAZE] > 0.0 ? (c - haze) / (1.0 - haze) : mix(c, vec3(0.85), -haze * 1.6);
        c = mix(vec3(luma(c)), c, 1.0 + 0.25 * v[DEHAZE]);
    }
    if (v[CLARITY] != 0.0) {
        l = clamp(luma(c), 0.0, 1.0);
        c += (l - around) * v[CLARITY] * 0.55 * (4.0 * l * (1.0 - l));
    }
    if (v[CONTRAST] != 0.0) {
        vec3 s = clamp(c, 0.0, 1.0);
        c = v[CONTRAST] > 0.0 ? mix(c, s * s * (3.0 - 2.0 * s), v[CONTRAST]) : mix(c, 0.5 + (c - 0.5) * 0.4, -v[CONTRAST]);
    }

    c = clamp(c, 0.0, 1.0);
    vec3 moved = vec3(0.0);
    for (int i = 0; i < 5; i++) { // the curve: each slider moves its own fifth, and fades out into the next ones
        vec3 near = max(vec3(0.0), 1.0 - abs(c * 4.0 - float(i)));
        moved += 0.25 * whole[CURVE + i] * near * near * (3.0 - 2.0 * near);
    }
    c = clamp(c + moved, 0.0, 1.0);
    l = luma(c);
    float colorful = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    c = l + (c - l) * (1.0 + v[SATURATION]) * (1.0 + v[VIBRANCE] * (v[VIBRANCE] > 0.0 ? 1.0 - colorful : 0.7));
    for (int i = -1; i < 4; i++) { // the overlay gives another colour, just as bright; white and black stay
        vec3 other = tone(i < 0 ? whole[COLOR_HUE] : local[i * COUNT + COLOR_HUE]);
        float room = min((1.0 - l) / max(other.r, max(other.g, other.b)), -l / min(other.r, min(other.g, other.b)));
        c = mix(c, l + other * min(room, 0.7), i < 0 ? whole[COLOR_TONE] : cover[i] * local[i * COUNT + COLOR_TONE]);
    }
    c += 0.5 * (tone(whole[SHADOW_HUE]) * whole[SHADOW_TONE] * (1.0 - smoothstep(0.0, 0.65, l))
        + tone(whole[HIGHLIGHT_HUE]) * whole[HIGHLIGHT_TONE] * smoothstep(0.35, 1.0, l));
    c = c * (1.0 - 0.3 * whole[FADE]) + 0.22 * whole[FADE];

    if (v[VIGNETTE] != 0.0) {
        float edge = smoothstep(0.25, 1.05, length(at - 0.5) * 1.414);
        c = v[VIGNETTE] < 0.0 ? c * (1.0 + 0.85 * v[VIGNETTE] * edge) : mix(c, vec3(1.0), 0.8 * v[VIGNETTE] * edge);
    }
    if (v[GRAIN] > 0.0) {
        l = clamp(luma(c), 0.0, 1.0);
        c += (smoothNoise(at * size * 1100.0) - 0.5) * 0.3 * v[GRAIN] * (0.35 + 2.6 * l * (1.0 - l));
    }
    if (shown >= 0) c = mix(c, vec3(1.0, 0.16, 0.14), 0.5 * cover[shown]);
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
