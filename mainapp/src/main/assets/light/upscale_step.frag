#version 300 es
// A ninth of a layer of LunaLight's upscaler: what one of the nine neighbours adds to 16 of the results. The nine are
// drawn over each other and add up. In one go they need more numbers than a phone's GPU keeps at hand, and that took
// twice as long. SLICES is how many times four numbers each pixel of the layer before has.
precision mediump float;
precision highp int;
precision mediump sampler2DArray;

uniform sampler2DArray from;
layout(std140) uniform Step {
    mat4 weights[SLICES * 4];
    vec4 slope[SLICES];   // the PReLU of the layer before
    ivec4 neighbour;      // x and y
};

layout(location = 0) out vec4 a;
layout(location = 1) out vec4 b;
layout(location = 2) out vec4 c;
layout(location = 3) out vec4 d;

void main() {
    ivec2 at = clamp(ivec2(gl_FragCoord.xy) + neighbour.xy, ivec2(0), textureSize(from, 0).xy - 1);
    a = b = c = d = vec4(0.0);
    for (int i = 0; i < SLICES; i++) {
        vec4 v = texelFetch(from, ivec3(at, i), 0);
        v = max(v, 0.0) + slope[i] * min(v, 0.0);
        a += weights[i * 4] * v;
        b += weights[i * 4 + 1] * v;
        c += weights[i * 4 + 2] * v;
        d += weights[i * 4 + 3] * v;
    }
}
