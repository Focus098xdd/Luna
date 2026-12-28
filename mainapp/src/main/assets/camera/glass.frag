#version 300 es
// The frosted glass behind LunaCamera's controls. Drawn twice: first it softens a small copy of the screen (soften > 0),
// then it draws one piece of glass that shows this copy, bent at the rim, darkened so that white text can be read on it.
precision highp float;

uniform sampler2D behind;
uniform vec2 screen;    // in pixels
uniform float soften;   // how far, in parts of the copy's height; 0 draws glass
uniform vec4 box;       // middle and half the size, in pixels from the bottom left
uniform float corner;
uniform float dark;     // 0..1
uniform float dp;

in highp vec2 at;
out vec4 color;

vec3 softened() {
    vec3 sum = vec3(0.0);
    float all = 0.0;
    for (int i = 0; i < 32; i++) { // a spiral of points, the outer ones count less
        float r = sqrt((float(i) + 0.5) / 32.0);
        float turn = float(i) * 2.39996;
        float weight = exp(-3.0 * r * r);
        sum += weight * texture(behind, at + soften * r * vec2(cos(turn) * screen.y / screen.x, sin(turn))).rgb;
        all += weight;
    }
    return sum / all;
}

void main() {
    if (soften > 0.0) {
        color = vec4(softened(), 1.0);
        return;
    }
    vec2 from = gl_FragCoord.xy - box.xy;
    vec2 q = abs(from) - box.zw + corner;
    float depth = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner; // below 0 inside
    vec2 outward = (q.x > 0.0 && q.y > 0.0 ? normalize(q) : q.x > q.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0)) * sign(from);
    float bend = clamp(1.0 + depth / (12.0 * dp), 0.0, 1.0);
    vec3 c = texture(behind, (gl_FragCoord.xy - outward * bend * bend * 16.0 * dp) / screen).rgb;
    c = clamp(mix(vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), c, 1.7), 0.0, 1.0);
    c = mix(c, vec3(0.15), dark);
    // Light from the top left catches the rim there, and across from it.
    float rim = smoothstep(-1.4 * dp, -0.2 * dp, depth);
    c += rim * (0.07 + 0.26 * pow(abs(dot(outward, vec2(-0.7071, 0.7071))), 4.0));
    c += (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0; // or dark ones show steps
    color = vec4(c, clamp(0.5 - depth, 0.0, 1.0));
}
