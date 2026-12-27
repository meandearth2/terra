#version 150
in vec3 Position;
uniform vec4 Rect;
out vec2 ndc;
void main() {
    ndc = mix(Rect.xy, Rect.zw, Position.xy);
    gl_Position = vec4(ndc, 0.0, 1.0);
}
