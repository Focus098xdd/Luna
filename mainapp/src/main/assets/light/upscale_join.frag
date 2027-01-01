#version 300 es
// The end of LunaLight's upscaler: the last layer has 16 values of each colour for every pixel, the 4 x 4 it becomes.
// They are what is missing to the plainly enlarged photo. For twice the size, 2 x 2 of them are averaged.
precision mediump float;
precision highp int;
precision mediump sampler2DArray;

uniform sampler2DArray detail;
uniform sampler2DArray photo;
uniform int by;           // 2 or 4

out vec4 color;

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    ivec2 pixel = at / by;
    int size = 4 / by;
    vec3 sum = vec3(0.0);
    for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
        ivec2 inner = at % by * size + ivec2(x, y);
        int i = inner.y * 4 + inner.x;
        for (int c = 0; c < 3; c++) sum[c] += texelFetch(detail, ivec3(pixel, c * 4 + i / 4), 0)[i % 4];
    }
    color = vec4(sum / float(size * size) + texelFetch(photo, ivec3(pixel, 0), 0).rgb, 1.0);
}
