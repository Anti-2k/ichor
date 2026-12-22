#version 450

// FXAA (Timothy Lottes' "FXAA PC console" form): each pixel blurred along the edge through it, found from the
// luma of its four diagonal neighbours, where the luma changes enough; elsewhere the pixel is left as it is.
layout(set = 0, binding = 0) uniform sampler2D frame;
layout(push_constant) uniform Push {
    vec2 texel;
} push;

layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 outColor;

const float REDUCE_MIN = 1.0 / 128.0;
const float REDUCE_MUL = 1.0 / 8.0;
const float SPAN_MAX = 8.0;
const vec3 LUMA = vec3(0.299, 0.587, 0.114);

void main() {
    vec3 nw = texture(frame, uv + vec2(-1.0, -1.0) * push.texel).rgb;
    vec3 ne = texture(frame, uv + vec2(1.0, -1.0) * push.texel).rgb;
    vec3 sw = texture(frame, uv + vec2(-1.0, 1.0) * push.texel).rgb;
    vec3 se = texture(frame, uv + vec2(1.0, 1.0) * push.texel).rgb;
    vec3 m = texture(frame, uv).rgb;
    float lumaNW = dot(nw, LUMA);
    float lumaNE = dot(ne, LUMA);
    float lumaSW = dot(sw, LUMA);
    float lumaSE = dot(se, LUMA);
    float lumaM = dot(m, LUMA);
    float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
    float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));

    vec2 dir = vec2(-((lumaNW + lumaNE) - (lumaSW + lumaSE)), (lumaNW + lumaSW) - (lumaNE + lumaSE));
    float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * (0.25 * REDUCE_MUL), REDUCE_MIN);
    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = clamp(dir * rcpDirMin, vec2(-SPAN_MAX), vec2(SPAN_MAX)) * push.texel;

    vec3 a = 0.5 * (texture(frame, uv + dir * (1.0 / 3.0 - 0.5)).rgb + texture(frame, uv + dir * (2.0 / 3.0 - 0.5)).rgb);
    vec3 b = a * 0.5 + 0.25 * (texture(frame, uv - dir * 0.5).rgb + texture(frame, uv + dir * 0.5).rgb);
    float lumaB = dot(b, LUMA);
    outColor = vec4(lumaB < lumaMin || lumaB > lumaMax ? a : b, 1.0);
}
