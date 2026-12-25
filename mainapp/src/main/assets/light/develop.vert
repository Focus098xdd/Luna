#version 300 es
// Draws the picture into a rectangle of the screen (rect: left, top, right, bottom in clip space).
uniform vec4 rect;
out highp vec2 at;
void main() {
    vec2 corner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    at = corner;
    gl_Position = vec4(mix(rect.xy, rect.zw, corner), 0.0, 1.0);
}
