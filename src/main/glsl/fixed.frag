#version 450
// OpenGL 1.x's fragment stage: two texture units with their texture environments (GL_COMBINE included),
// the alpha test and fog. The uniform block is the vertex shader's.

layout(location = 0) in vec4 vColor;
layout(location = 1) in vec4 vTexCoord0;
layout(location = 2) in vec2 vTexCoord1;
layout(location = 3) in float vFogDistance;

layout(std140, set = 0, binding = 0) uniform Fixed {
    mat4 projection;
    mat4 textureMatrix[2];
    vec4 normal;
    vec4 texCoord[2];
    vec4 fogColor;
    vec4 fog;
    vec4 lightModelAmbient;
    vec4 lightPosition[2];
    vec4 lightDiffuse[2];
    vec4 lightAmbient[2];
    vec4 materialAmbient;
    vec4 materialDiffuse;
    vec4 materialEmission;
    vec4 envColor[2];
    vec4 scale[2];      // RGB scale, alpha scale (GL_COMBINE)
    ivec4 env[2];       // mode, combine RGB, combine alpha, (enabled | base format << 1)
    ivec4 sourceRgb[2]; // three sources, three operands (one byte each)
    ivec4 sourceAlpha[2];
    ivec4 flags;
    vec4 alphaRef;
    vec4 objectPlane[4];
    vec4 eyePlane[4];
} u;

layout(set = 1, binding = 0) uniform sampler2D texture0;
layout(set = 2, binding = 0) uniform sampler2D texture1;

layout(location = 0) out vec4 outColor;

// Texture environment modes, in dev.lich.ichor.vk.Uniforms' numbering.
const int MODULATE = 0;
const int REPLACE = 1;
const int ADD = 2;
const int DECAL = 3;
const int BLEND = 4;
const int COMBINE = 5;
// Base formats: what a texture has besides the RGBA it is stored as.
const int RGBA = 0;
const int RGB = 1;
const int ALPHA = 2;
const int LUMINANCE = 3;
const int INTENSITY = 5;

vec4 source(int code, int unit, vec4 texel, vec4 previous, vec4 primary, vec4 t0, vec4 t1) {
    switch (code) {
        case 1: return u.envColor[unit];
        case 2: return primary;
        case 3: return previous;
        case 4: return t0;
        case 5: return t1;
        default: return texel;
    }
}

vec3 operandRgb(vec4 value, int operand) {
    switch (operand) {
        case 1: return 1.0 - value.rgb;
        case 2: return vec3(value.a);
        case 3: return vec3(1.0 - value.a);
        default: return value.rgb;
    }
}

float operandAlpha(vec4 value, int operand) {
    return operand == 3 ? 1.0 - value.a : value.a;
}

vec3 combineRgb(int function, vec3 a0, vec3 a1, vec3 a2) {
    switch (function) {
        case 0: return a0;
        case 2: return a0 + a1;
        case 3: return a0 + a1 - 0.5;
        case 4: return a0 * a2 + a1 * (1.0 - a2);
        case 5: return a0 - a1;
        case 6:
        case 7: return vec3(4.0 * dot(a0 - 0.5, a1 - 0.5));
        default: return a0 * a1;
    }
}

float combineAlpha(int function, float a0, float a1, float a2) {
    switch (function) {
        case 0: return a0;
        case 2: return a0 + a1;
        case 3: return a0 + a1 - 0.5;
        case 4: return a0 * a2 + a1 * (1.0 - a2);
        case 5: return a0 - a1;
        default: return a0 * a1;
    }
}

vec4 environment(int unit, vec4 texel, vec4 previous, vec4 primary, vec4 t0, vec4 t1) {
    ivec4 e = u.env[unit];
    int format = e.w >> 1;
    bool hasColor = format != ALPHA;
    bool hasAlpha = format != RGB && format != LUMINANCE;
    switch (e.x) {
        case REPLACE:
            return vec4(hasColor ? texel.rgb : previous.rgb, hasAlpha ? texel.a : previous.a);
        case ADD:
            return vec4(hasColor ? previous.rgb + texel.rgb : previous.rgb,
                        format == INTENSITY ? previous.a + texel.a : previous.a * texel.a);
        case DECAL:
            return vec4(format == RGB ? texel.rgb : mix(previous.rgb, texel.rgb, texel.a), previous.a);
        case BLEND:
            return vec4(hasColor ? mix(previous.rgb, u.envColor[unit].rgb, texel.rgb) : previous.rgb,
                        format == INTENSITY ? mix(previous.a, u.envColor[unit].a, texel.a) : previous.a * texel.a);
        case COMBINE: {
            ivec4 s = u.sourceRgb[unit];
            ivec4 a = u.sourceAlpha[unit];
            vec3 c0 = operandRgb(source(s.x, unit, texel, previous, primary, t0, t1), s.w & 255);
            vec3 c1 = operandRgb(source(s.y, unit, texel, previous, primary, t0, t1), (s.w >> 8) & 255);
            vec3 c2 = operandRgb(source(s.z, unit, texel, previous, primary, t0, t1), (s.w >> 16) & 255);
            float d0 = operandAlpha(source(a.x, unit, texel, previous, primary, t0, t1), a.w & 255);
            float d1 = operandAlpha(source(a.y, unit, texel, previous, primary, t0, t1), (a.w >> 8) & 255);
            float d2 = operandAlpha(source(a.z, unit, texel, previous, primary, t0, t1), (a.w >> 16) & 255);
            vec3 rgb = clamp(combineRgb(e.y, c0, c1, c2) * u.scale[unit].x, 0.0, 1.0);
            float alpha = e.y == 7 ? rgb.r : clamp(combineAlpha(e.z, d0, d1, d2) * u.scale[unit].y, 0.0, 1.0);
            return vec4(rgb, alpha);
        }
        default:
            return previous * texel;
    }
}

bool passes(int function, float alpha, float reference) {
    switch (function) {
        case 1: return false;
        case 2: return alpha < reference;
        case 3: return alpha == reference;
        case 4: return alpha <= reference;
        case 5: return alpha > reference;
        case 6: return alpha != reference;
        case 7: return alpha >= reference;
        default: return true;
    }
}

void main() {
    vec4 primary = vColor;
    vec4 color = primary;
    bool unit0 = (u.env[0].w & 1) != 0;
    bool unit1 = (u.env[1].w & 1) != 0;
    vec4 t0 = unit0 ? texture(texture0, vTexCoord0.xy / vTexCoord0.w) : vec4(1.0);
    vec4 t1 = unit1 ? texture(texture1, vTexCoord1) : vec4(1.0);
    if (unit0) {
        color = clamp(environment(0, t0, color, primary, t0, t1), 0.0, 1.0);
    }
    if (unit1) {
        color = clamp(environment(1, t1, color, primary, t0, t1), 0.0, 1.0);
    }
    if (!passes(u.flags.y, color.a, u.alphaRef.x)) {
        discard;
    }
    int mode = int(u.fog.x);
    if (mode != 0) {
        float d = vFogDistance;
        float f = mode == 1 ? (u.fog.w - d) / (u.fog.w - u.fog.z)
                : mode == 2 ? exp(-u.fog.y * d)
                : exp(-(u.fog.y * d) * (u.fog.y * d));
        color.rgb = mix(u.fogColor.rgb, color.rgb, clamp(f, 0.0, 1.0));
    }
    outColor = color;
}
