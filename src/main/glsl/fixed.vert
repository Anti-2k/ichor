#version 450
// OpenGL 1.x's vertex stage: transform, per-vertex lighting (directional and positional lights, color
// material), texture coordinate generation and matrices, and the eye distance fog needs.
// The uniform block is laid out by dev.lich.ichor.vk.Uniforms; keep the two in step.
// With TERRAIN defined it reads chunk sections' compact vertices instead (dev.lich.ichor.gl.Geometry.compact):
// variant terrain.vert TERRAIN

#ifdef TERRAIN
layout(location = 0) in uvec4 aPacked; // x, y, z: (p + 8) * 2048; w: the lightmap coordinate, block | sky << 8
layout(location = 1) in vec4 aColor;
layout(location = 2) in vec2 aTexCoord0;
#else
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec4 aColor;
layout(location = 2) in vec2 aTexCoord0;
layout(location = 3) in vec2 aTexCoord1;
layout(location = 4) in vec3 aNormal;
#endif

// The draw's own data, one instance's worth per draw (dev.lich.ichor.vk.Uniforms.writeDraw): draws differ in
// little more than these, and passing them this way lets many draws go to the GPU in one indirect call.
layout(location = 5) in mat4 iModelview;
layout(location = 9) in vec4 iColor;
layout(location = 10) in vec2 iTexCoord1; // the current lightmap coordinate, which the game sets for every entity
layout(location = 11) in int iAttributes; // 1 color, 2 texture coordinate 0, 4 texture coordinate 1, 8 normal: else the current value

// Whether the image drawn into has its top row first (vk.Renderer.targetUpright).
layout(constant_id = 0) const bool ICHOR_FLIP = true;

layout(std140, set = 0, binding = 0) uniform Fixed {
    mat4 projection;
    mat4 textureMatrix[2];
    vec4 normal;
    vec4 texCoord[2];
    vec4 fogColor;
    vec4 fog; // mode (0 off, 1 linear, 2 exp, 3 exp2), density, start, end
    vec4 lightModelAmbient;
    vec4 lightPosition[2];
    vec4 lightDiffuse[2];
    vec4 lightAmbient[2];
    vec4 materialAmbient;
    vec4 materialDiffuse;
    vec4 materialEmission;
    vec4 envColor[2];
    vec4 scale[2];
    ivec4 env[2];
    ivec4 sourceRgb[2];
    ivec4 sourceAlpha[2];
    ivec4 flags; // x: features, y: alpha function, z: texgen modes of unit 0 (2 bits per coordinate)
    vec4 alphaRef;
    vec4 objectPlane[4];
    vec4 eyePlane[4];
} u;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec4 vTexCoord0;
layout(location = 2) out vec2 vTexCoord1;
layout(location = 3) out float vFogDistance;

const int LIGHTING = 1;
const int LIGHT0 = 2;
const int LIGHT1 = 4;
const int COLOR_MATERIAL = 8;
const int RADIAL_FOG = 64;

float generate(int coordinate, vec4 object, vec4 eye, float given) {
    int mode = (u.flags.z >> (coordinate * 2)) & 3;
    if (mode == 1) {
        return dot(u.objectPlane[coordinate], object);
    }
    if (mode == 2) {
        return dot(u.eyePlane[coordinate], eye);
    }
    return given;
}

void main() {
#ifdef TERRAIN
    vec3 position = vec3(aPacked.xyz) * (1.0 / 2048.0) - 8.0;
    vec2 texCoord1 = vec2(float(aPacked.w & 255u), float(aPacked.w >> 8));
    vec3 normalIn = u.normal.xyz;
#else
    vec3 position = aPosition;
    vec2 texCoord1 = aTexCoord1;
    vec3 normalIn = aNormal;
#endif
    vec4 object = vec4(position, 1.0);
    vec4 eye = iModelview * object;
    vec4 clip = u.projection * eye;
    // OpenGL's window has y up and depth in [-1, 1]; Vulkan's has y down and depth in [0, 1].
    // A framebuffer object's image is kept as OpenGL has it.
    if (ICHOR_FLIP) {
        clip.y = -clip.y;
    }
    clip.z = (clip.z + clip.w) * 0.5;
    gl_Position = clip;
    gl_PointSize = 1.0;

    vec4 color = (iAttributes & 1) != 0 ? aColor : iColor;
    int features = u.flags.x;
    if ((features & LIGHTING) != 0) {
        vec3 n = (iAttributes & 8) != 0 ? normalIn : u.normal.xyz;
        float given = length(n);
        n = transpose(inverse(mat3(iModelview))) * n;
        // How long the normal is when it's lit (normal.w). GL_NORMALIZE (0): one. GL_RESCALE_NORMAL (1): as long as it
        // was given, the matrix's scale taken out: the game gives signs' text one a hundredth long, which leaves it
        // the ambient light only, the dark colours signs are known for. Neither (2): as the matrix makes it, longer
        // where it shrinks things (1.7.10's sign boards are brighter for it), but not shorter than one: drivers (an
        // AMD one, at least) don't darken what's drawn larger, and mods count on that: NEI turns GL_RESCALE_NORMAL
        // off before each slot's item, whose block the game draws scaled 10 times.
        float scaled = length(n);
        if (scaled > 0.0) {
            n *= (u.normal.w == 0.0 ? 1.0 : u.normal.w == 1.0 ? given : max(scaled, 1.0)) / scaled;
        }
        bool tracks = (features & COLOR_MATERIAL) != 0;
        vec4 ambient = tracks ? color : u.materialAmbient;
        vec4 diffuse = tracks ? color : u.materialDiffuse;
        vec3 lit = u.materialEmission.rgb + ambient.rgb * u.lightModelAmbient.rgb;
        for (int i = 0; i < 2; i++) {
            if ((features & (LIGHT0 << i)) == 0) {
                continue;
            }
            vec4 position = u.lightPosition[i];
            vec3 direction = position.w == 0.0 ? normalize(position.xyz) : normalize(position.xyz - eye.xyz * position.w);
            lit += ambient.rgb * u.lightAmbient[i].rgb + max(dot(n, direction), 0.0) * diffuse.rgb * u.lightDiffuse[i].rgb;
        }
        color = vec4(clamp(lit, 0.0, 1.0), diffuse.a);
    }
    vColor = color;

    vec4 t0 = (iAttributes & 2) != 0 ? vec4(aTexCoord0, 0.0, 1.0) : u.texCoord[0];
    if (u.flags.z != 0) {
        t0 = vec4(generate(0, object, eye, t0.x), generate(1, object, eye, t0.y),
                  generate(2, object, eye, t0.z), generate(3, object, eye, t0.w));
    }
    vTexCoord0 = u.textureMatrix[0] * t0;
    vec4 t1 = vec4((iAttributes & 4) != 0 ? texCoord1 : iTexCoord1, 0.0, 1.0);
    vec4 m1 = u.textureMatrix[1] * t1;
    vTexCoord1 = m1.xy / m1.w;

    vFogDistance = (features & RADIAL_FOG) != 0 ? length(eye.xyz) : abs(eye.z);
}
