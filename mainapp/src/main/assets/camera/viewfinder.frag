#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
// LunaCamera's viewfinder: the camera's picture, through a LUT, with the aids drawn over it. The aids measure the
// picture before the LUT, because that is what the sensor saw.
precision highp float;
precision highp sampler3D;

uniform samplerExternalOES frame;
uniform mat4 toFrame;     // SurfaceTexture's matrix
uniform vec2 texel;       // one pixel of the frame
uniform sampler3D lut;
uniform float lutSide;    // 0 for no LUT
uniform float zebra;      // stripes from this brightness on; 0 for none
uniform float stripe;     // their width in pixels
uniform vec4 peaking;     // the colour for what is in focus; alpha 0 for none
uniform bool falseColor;

in highp vec2 at;
out vec4 color;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

float lumaAt(vec2 place) { return luma(texture(frame, place).rgb); }

vec3 exposure(float y) {
    if (y < 0.03) return vec3(0.45, 0.0, 0.65);  // purple: black
    if (y < 0.10) return vec3(0.0, 0.25, 0.85);  // blue: almost black
    if (y > 0.97) return vec3(0.9, 0.05, 0.05);  // red: white
    if (y > 0.90) return vec3(0.98, 0.85, 0.1);  // yellow: almost white
    if (y > 0.38 && y < 0.45) return vec3(0.15, 0.7, 0.2);   // green: a grey card, darker skin
    if (y > 0.52 && y < 0.60) return vec3(0.98, 0.55, 0.7);  // pink: lighter skin
    return vec3(y);
}

void main() {
    vec2 place = (toFrame * vec4(at, 0.0, 1.0)).xy;
    vec3 seen = clamp(texture(frame, place).rgb, 0.0, 1.0);
    float y = luma(seen);
    vec3 c = seen;
    if (falseColor) c = exposure(y);
    else if (lutSide > 0.0) c = texture(lut, seen * ((lutSide - 1.0) / lutSide) + 0.5 / lutSide).rgb;
    if (peaking.a > 0.0) {
        float edge = abs(4.0 * y - lumaAt(place + vec2(texel.x, 0.0)) - lumaAt(place - vec2(texel.x, 0.0))
            - lumaAt(place + vec2(0.0, texel.y)) - lumaAt(place - vec2(0.0, texel.y)));
        c = mix(c, peaking.rgb, smoothstep(0.10, 0.18, edge));
    }
    if (zebra > 0.0 && y >= zebra) c = fract((gl_FragCoord.x + gl_FragCoord.y) / (2.0 * stripe)) < 0.5 ? vec3(0.05) : vec3(1.0);
    color = vec4(c, 1.0);
}
