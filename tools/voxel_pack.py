"""Writes a shader pack that checks what Iris adds to OptiFine's shaders: compute shaders, images, storage buffers,
blending per buffer, the passes before the world and after the shadow map (tools/scenes/shadervoxels.txt, which says
what every shot should show: green is right, red wrong).

    python -I tools/voxel_pack.py    # build/testpacks/voxel-test.zip
"""
import os
import zipfile

VERSION = "#version 430 compatibility\n"
CHECKS = """layout(std430, binding = 0) buffer Checks {
    uint fromSetup;
    uint frames;
    uint fromIndirect;
    uint fragments;
};
"""
# The volume of 64 blocks around the camera: every block of the terrain, noted as the shadow map is drawn.
VOXEL = """attribute vec4 mc_Entity;
attribute vec4 at_midBlock;
uniform vec3 cameraPositionFract;
vec3 voxel(mat4 toPlayer) {
    vec3 middle = gl_Vertex.xyz + at_midBlock.xyz / 64.0;
    return (toPlayer * (gl_ModelViewMatrix * vec4(middle, 1.0))).xyz + cameraPositionFract + 32.0;
}
uint known() {
    return mc_Entity.x < 0.0 ? 1u : uint(mc_Entity.x);
}
"""
FULL_SCREEN = VERSION + """out vec2 coord;
void main() {
    gl_Position = ftransform();
    coord = gl_MultiTexCoord0.xy;
}
"""

SHADOW_VERTEX = VERSION + VOXEL + """uniform mat4 shadowModelViewInverse;
uniform int renderStage;
layout(r32ui) uniform writeonly uimage3D voxels;
void main() {
    gl_Position = ftransform();
    vec3 at = voxel(shadowModelViewInverse);
    bool terrain = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
            || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED || renderStage == MC_RENDER_STAGE_TERRAIN_TRANSLUCENT;
    if (terrain && gl_VertexID % 4 == 0 && all(equal(clamp(at, 0.0, 63.99), at))) {
        imageStore(voxels, ivec3(at), uvec4(known()));
    }
}
"""
SHADOW_FRAGMENT = VERSION + """const int shadowMapResolution = 512;
const float shadowDistance = 64.0;
const float voxelDistance = 32.0;
uniform sampler2D shadowtex0;
void main() {
    gl_FragData[0] = vec4(1.0, 0.0, 0.0, 1.0);
}
"""
# Copies the volume one block to the side, so a pass that doesn't run, or runs too early, shows.
SHADOWCOMP = VERSION + """layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
const ivec3 workGroups = ivec3(8, 8, 8);
uniform usampler3D voxelSampler;
layout(r32ui) uniform writeonly uimage3D moved;
void main() {
    ivec3 at = ivec3(gl_GlobalInvocationID);
    imageStore(moved, at, texelFetch(voxelSampler, at + ivec3(1, 0, 0), 0));
}
"""
SHADOWCOMP_FRAGMENT = VERSION + """in vec2 coord;
uniform sampler2D shadowcolor0;
void main() {
    gl_FragData[0] = vec4(0.0, texture(shadowcolor0, coord).a, 0.0, 1.0);
}
"""

TERRAIN_VERTEX = VERSION + VOXEL + """uniform mat4 gbufferModelViewInverse;
flat out vec3 at;
flat out uint id;
out vec2 uv;
void main() {
    gl_Position = ftransform();
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    at = voxel(gbufferModelViewInverse);
    id = known();
}
"""
TERRAIN_FRAGMENT = VERSION + CHECKS + """flat in vec3 at;
flat in uint id;
in vec2 uv;
uniform sampler2D gtexture;
uniform usampler3D voxelSampler, movedSampler;
void main() {
    vec4 color = texture(gtexture, uv);
    if (color.a < 0.1) discard;
    float bright = 0.4 + 0.6 * color.g;
    vec3 paint = vec3(0.3);
    if (all(equal(clamp(at, 1.5, 62.5), at))) {
        bool right = texelFetch(voxelSampler, ivec3(at), 0).r == id && texelFetch(movedSampler, ivec3(at) - ivec3(1, 0, 0), 0).r == id;
        paint = right ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    }
    atomicAdd(fragments, 1u);
    gl_FragData[0] = vec4(paint * bright, 1.0);
}
"""
# Buffer 0 is blended as the draw is, buffer 1 isn't, or its colour's alpha would leave nothing of it.
WATER_VERTEX = VERSION + """void main() {
    gl_Position = ftransform();
}
"""
WATER_FRAGMENT = VERSION + """/* DRAWBUFFERS:01 */
void main() {
    gl_FragData[0] = vec4(1.0, 0.0, 0.0, 0.5);
    gl_FragData[1] = vec4(0.0, 1.0, 1.0, 0.0);
}
"""

SETUP = VERSION + CHECKS + """layout(std430, binding = 1) buffer Groups {
    uvec4 unused;
    uvec3 groups;
};
layout(local_size_x = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
void main() {
    fromSetup = 42u;
    groups = uvec3(2u, 1u, 1u);
}
"""
BEGIN = VERSION + CHECKS + """layout(local_size_x = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
void main() {
    frames++;
    fromIndirect = 0u;
    fragments = 0u;
}
"""
PREPARE = VERSION + """in vec2 coord;
/* DRAWBUFFERS:4 */
void main() {
    gl_FragData[0] = vec4(coord, 0.25, 1.0);
}
"""
# The first stage of deferred is two compute shaders: the second builds on the first's.
DEFERRED = VERSION + """layout(local_size_x = 16, local_size_y = 16) in;
const vec2 workGroupsRender = vec2(1.0, 1.0);
layout(rgba8) uniform image2D colorimg5;
void main() {
    imageStore(colorimg5, ivec2(gl_GlobalInvocationID.xy), vec4(0.0, 0.5, 0.0, 1.0));
}
"""
DEFERRED_A = DEFERRED.replace("vec4(0.0, 0.5, 0.0, 1.0)", "imageLoad(colorimg5, ivec2(gl_GlobalInvocationID.xy)) * 2.0")
COMPOSITE = VERSION + """layout(local_size_x = 8, local_size_y = 8) in;
const vec2 workGroupsRender = vec2(0.5, 0.5);
layout(rgba16f) uniform writeonly image2D halfSize;
void main() {
    imageStore(halfSize, ivec2(gl_GlobalInvocationID.xy), vec4(vec2(gl_GlobalInvocationID.xy) + 0.5, 0.0, 1.0));
}
"""
INDIRECT = VERSION + CHECKS + """layout(local_size_x = 4) in;
void main() {
    atomicAdd(fromIndirect, 1u);
}
"""
FINAL = VERSION + CHECKS + """in vec2 coord;
/*
const int colortex5Format = RGBA8;
const int colortex4Format = RGBA16F;
*/
uniform sampler2D colortex0, colortex1, colortex4, colortex5, halfSampler, shadowcolor0;
uniform float viewWidth, viewHeight;
uniform vec3 cameraPosition, cameraPositionFract;
uniform ivec3 cameraPositionInt;
bool check(int n) {
    if (n == 0) return fromSetup == 42u;
    if (n == 1) return frames > 1u;
    if (n == 2) return distance(texture(colortex4, coord).xyz, vec3(coord, 0.25)) < 0.01;
    if (n == 3) return distance(texture(colortex5, coord).rgb, vec3(0.0, 1.0, 0.0)) < 0.02;
    if (n == 4) return distance(texture(halfSampler, coord).xy, coord * floor(vec2(viewWidth, viewHeight) * 0.5)) < 1.0;
    if (n == 5) return fromIndirect == 8u;
    if (n == 6) return fragments > 0u;
    if (n == 7) return distance(texture(shadowcolor0, vec2(0.5)).rgb, vec3(0.0, 1.0, 0.0)) < 0.02;
    return distance(mod(vec3(cameraPositionInt) + cameraPositionFract, 1000.0), mod(cameraPosition, 1000.0)) < 0.01;
}
void main() {
    // The buffer is cleared to white.
    vec3 color = mix(vec3(0.0, 1.0, 1.0), texture(colortex0, coord).rgb, texture(colortex1, coord).r);
    vec2 square = vec2(coord.x * 18.0, (1.0 - coord.y) * 9.0);
    if (square.y < 1.0) {
        vec2 within = fract(square);
        color = any(lessThan(within, vec2(0.1))) || square.x >= 9.0 ? vec3(0.0) : check(int(square.x)) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    }
    gl_FragColor = vec4(color, 1.0);
}
"""

FILES = {
    "setup.csh": SETUP, "begin.csh": BEGIN, "shadow.vsh": SHADOW_VERTEX, "shadow.fsh": SHADOW_FRAGMENT,
    "shadowcomp.csh": SHADOWCOMP, "shadowcomp.vsh": FULL_SCREEN, "shadowcomp.fsh": SHADOWCOMP_FRAGMENT,
    "prepare.vsh": FULL_SCREEN, "prepare.fsh": PREPARE,
    "gbuffers_terrain.vsh": TERRAIN_VERTEX, "gbuffers_terrain.fsh": TERRAIN_FRAGMENT,
    "gbuffers_water.vsh": WATER_VERTEX, "gbuffers_water.fsh": WATER_FRAGMENT,
    "deferred.csh": DEFERRED, "deferred_a.csh": DEFERRED_A, "composite.csh": COMPOSITE, "composite1.csh": INDIRECT,
    "final.vsh": FULL_SCREEN, "final.fsh": FINAL,
    "block.properties": "block.10001=glowstone\nblock.10002=torch\nblock.10003=stone_stairs\nblock.10004=stone_slab\n"
                        "block.10005=leaves leaves2\nblock.10006=tallgrass\nblock.10007=fence\nblock.10008=grass dirt\n",
    "shaders.properties": """clouds=off
iris.features.required=COMPUTE_SHADERS CUSTOM_IMAGES SSBO PER_BUFFER_BLENDING
shadow.culling=reversed
image.voxels=voxelSampler red_integer r32ui unsigned_int true false 64 64 64
image.moved=movedSampler red_integer r32ui unsigned_int false false 64 64 64
image.halfSize=halfSampler rgba rgba16f half_float false true 0.5 0.5
bufferObject.0=16
bufferObject.1=32
indirect.composite1=1 16
blend.gbuffers_water.colortex1=off
""",
}

out = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "build", "testpacks", "voxel-test.zip")
os.makedirs(os.path.dirname(out), exist_ok=True)
with zipfile.ZipFile(out, "w") as z:
    for name, text in FILES.items():
        z.writestr("shaders/" + name, text)
print(out)
