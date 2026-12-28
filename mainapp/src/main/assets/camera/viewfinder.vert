#version 300 es
// Draws the camera's picture into a rectangle of the screen (rect: left, bottom, right, top in clip space).
uniform vec4 rect;
uniform vec4 turn;  // from the screen's directions to the camera's: two rows
out highp vec2 at;
void main() {
    vec2 corner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    vec2 middle = corner - 0.5;
    at = vec2(dot(turn.xy, middle), dot(turn.zw, middle)) + 0.5;
    gl_Position = vec4(mix(rect.xy, rect.zw, corner), 0.0, 1.0);
}
