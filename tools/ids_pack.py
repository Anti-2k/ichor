"""Writes a shader pack that paints things by the ids the mod gives them, to check mc_Entity, entityId, blockEntityId,
heldItemId and entityColor (tools/scenes/shaderids.txt, which says what every shot should show).

    python -I tools/ids_pack.py    # build/testpacks/ids-test.zip
"""
import os
import zipfile

VERTEX = """#version 120
attribute vec4 mc_Entity;
attribute vec4 mc_midTexCoord;
attribute vec4 at_tangent;
uniform int entityId, blockEntityId, heldItemId;
uniform vec4 entityColor;
varying vec4 paint;
varying vec2 coord;
vec3 known(int id) {
    if (id == 10001) return vec3(1.0, 0.0, 0.0);
    if (id == 10002) return vec3(0.0, 1.0, 0.0);
    if (id == 10003) return vec3(0.0, 0.0, 1.0);
    if (id == 10004) return vec3(1.0, 1.0, 0.0);
    if (id == 10005) return vec3(1.0, 0.0, 1.0);
    if (id == 10006) return vec3(0.0, 1.0, 1.0);
    return vec3(0.25);
}
void main() {
    gl_Position = ftransform();
    coord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    paint = vec4(known(%s), 1.0);
%s}
"""
FRAGMENT = """#version 120
uniform sampler2D texture;
varying vec4 paint;
varying vec2 coord;
void main() {
    gl_FragData[0] = vec4(paint.rgb, texture2D(texture, coord).a);
}
"""
# What no id is known for: terrain by its metadata (grey) over its render type.
TERRAIN = """    if (paint.r == 0.25 && paint.g == 0.25 && paint.b == 0.25) {
        paint.rgb = vec3(0.1 + mc_Entity.z / 20.0);
    }
"""
ENTITY = """    paint.rgb = mix(paint.rgb, entityColor.rgb, entityColor.a * 2.0);
"""

FILES = {
    "gbuffers_terrain": ("int(mc_Entity.x)", TERRAIN),
    "gbuffers_water": ("int(mc_Entity.x)", TERRAIN),
    "gbuffers_entities": ("entityId", ENTITY),
    "gbuffers_block": ("blockEntityId", ""),
    "gbuffers_hand": ("heldItemId", ""),
}
PROPERTIES = {
    "block.properties": """#if MC_VERSION >= 11300
block.10001=short_grass
#else
# One over two lines, as packs have them
block.10001=tallgrass minecraft:double_plant:half=lower \\
 snow_layer:layers=1
block.10002=minecraft:double_plant:half=upper glowstone
block.10003=water flowing_water enchanting_table
block.10004=snow_layer:layers=2,3 wool:14 standing_sign
block.10005=leaves leaves2
#endif
block.10006=tallgrass chest
""",
    "entity.properties": "entity.10001=minecraft:cow\nentity.10002=villager_golem\nentity.10003=magma_cube item\n",
    "item.properties": "item.10004=minecraft:diamond_sword\nitem.10005=minecraft:stick\n",
    "shaders.properties": "clouds=off\n",
}

out = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "build", "testpacks", "ids-test.zip")
os.makedirs(os.path.dirname(out), exist_ok=True)
with zipfile.ZipFile(out, "w") as z:
    for name, (known, more) in FILES.items():
        z.writestr("shaders/" + name + ".vsh", VERTEX % (known, more))
        z.writestr("shaders/" + name + ".fsh", FRAGMENT)
    for name, text in PROPERTIES.items():
        z.writestr("shaders/" + name, text)
print(out)
