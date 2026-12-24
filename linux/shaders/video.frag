#version 440
// Turns the camera's brightness and colour planes into red, green and blue.
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 fragColor;
layout(std140, binding = 0) uniform buf {
    mat4 matrix;
    mat4 colour;
    float opacity;
};
layout(binding = 1) uniform sampler2D planeY;
layout(binding = 2) uniform sampler2D planeU;
layout(binding = 3) uniform sampler2D planeV;
void main() {
    vec4 yuv = vec4(texture(planeY, uv).r, texture(planeU, uv).r, texture(planeV, uv).r, 1.0);
    fragColor = vec4(clamp((colour * yuv).rgb, 0.0, 1.0), 1.0) * opacity;
}
