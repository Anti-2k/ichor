#version 450

// FXAA's pass (vk.Fxaa): one triangle covering the screen, its texture coordinates 0..1 over the frame.
layout(location = 0) out vec2 uv;

void main() {
    uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
}
