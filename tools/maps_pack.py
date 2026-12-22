"""Writes a shader pack that shows textures' normal and specular maps and custom textures in raw formats, and a resource
pack with such maps (tools/scenes/shadermaps.txt, which says what its shot should show).

    python -I tools/maps_pack.py    # build/testpacks/maps-test.zip and maps-test-resources.zip
"""
import io
import os
import struct
import zipfile

from PIL import Image

VERTEX = """#version 120
varying vec2 coord;
void main() {
    gl_Position = ftransform();
    coord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
}
"""
WORLD = """#version 120
uniform sampler2D texture, normals, specular;
uniform ivec2 atlasSize;
uniform float viewWidth, viewHeight;
varying vec2 coord;
void main() {
    vec3 map = gl_FragCoord.x < viewWidth * 0.5 ? texture2D(normals, coord).rgb : texture2D(specular, coord).rgb;
    gl_FragData[0] = vec4(gl_FragCoord.y < viewHeight * 0.05 ? vec3(float(atlasSize.x) / 1024.0) : map, texture2D(texture, coord).a);
}
"""
FINAL_VERTEX = """#version 120
varying vec2 at;
void main() {
    gl_Position = ftransform();
    at = gl_MultiTexCoord0.xy;
}
"""
# Along the left edge, from the bottom: the 1D, 2D and 3D textures, the integer one and the game's atlas.
FINAL = """#version 130
uniform sampler2D colortex0;
uniform sampler1D colortex4;
uniform sampler2D colortex5;
uniform sampler3D colortex6;
uniform usampler2D colortex7;
uniform sampler2D blocks;
in vec2 at;
void main() {
    vec4 color = texture(colortex0, at);
    vec2 square = vec2(at.x * 10.0, fract(at.y * 5.0));
    if (square.x < 1.0) {
        int row = int(at.y * 5.0);
        color = row == 0 ? texture(colortex4, square.x) : row == 1 ? texture(colortex5, square)
                : row == 2 ? texture(colortex6, vec3(square, 0.75)) : row == 3 ? vec4(texture(colortex7, square)) / 1000.0
                : texture(blocks, square);
    }
    gl_FragColor = vec4(color.rgb, 1.0);
}
"""


def quarters(size, a, b, c, d):
    """An image of four colours: upper left, upper right, lower left, lower right."""
    image = Image.new("RGBA", (size, size))
    half = size // 2
    for i, color in enumerate((a, b, c, d)):
        image.paste(color, (i % 2 * half, i // 2 * half, i % 2 * half + half, i // 2 * half + half))
    out = io.BytesIO()
    image.save(out, "PNG")
    return out.getvalue()


RED, GREEN, BLUE, YELLOW = (255, 0, 0, 255), (0, 255, 0, 255), (0, 0, 255, 255), (255, 255, 0, 255)

root = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "build", "testpacks")
os.makedirs(root, exist_ok=True)
with zipfile.ZipFile(os.path.join(root, "maps-test.zip"), "w") as z:
    for name in ("terrain", "water", "entities", "hand"):
        z.writestr("shaders/gbuffers_" + name + ".vsh", VERTEX)
        z.writestr("shaders/gbuffers_" + name + ".fsh", WORLD)
    z.writestr("shaders/final.vsh", FINAL_VERTEX)
    z.writestr("shaders/final.fsh", FINAL)
    z.writestr("shaders/shaders.properties", """clouds=off
texture.composite.colortex4=data/line.dat TEXTURE_1D RGB8 2 RGB UNSIGNED_BYTE
texture.composite.gaux2=data/plane.dat TEXTURE_2D RG16F 2 2 RG FLOAT
texture.composite.colortex6=/data/volume.dat TEXTURE_3D RGBA8 1 1 2 BGRA UNSIGNED_BYTE
texture.composite.colortex7=data/integers.dat TEXTURE_2D RGB16UI 2 1 RGB_INTEGER UNSIGNED_SHORT
customTexture.blocks=minecraft:textures/atlas/blocks.png
""")
    # Red to blue; red to the right and green to the top; a green layer over a red one; 1000 red, then 500 green.
    z.writestr("shaders/data/line.dat", bytes((255, 0, 0, 0, 0, 255)))
    z.writestr("shaders/data/plane.dat", struct.pack("<8f", 0, 0, 1, 0, 0, 1, 1, 1))
    z.writestr("shaders/data/volume.dat", bytes((0, 0, 255, 255, 0, 255, 0, 255)))
    z.writestr("shaders/data/volume.dat.mcmeta", '{"texture": {"blur": false}}')
    z.writestr("shaders/data/integers.dat", struct.pack("<6H", 1000, 0, 0, 0, 500, 0))

with zipfile.ZipFile(os.path.join(root, "maps-test-resources.zip"), "w") as z:
    z.writestr("pack.mcmeta", '{"pack": {"pack_format": 1, "description": "Normal and specular maps"}}')
    blocks = "assets/minecraft/textures/blocks/"
    z.writestr(blocks + "stone_n.png", quarters(16, RED, GREEN, BLUE, YELLOW))
    z.writestr(blocks + "stone_s.png", quarters(64, RED, GREEN, BLUE, YELLOW))
    z.writestr(blocks + "wool_colored_red_n.png", quarters(8, GREEN, GREEN, GREEN, GREEN))
    z.writestr("assets/minecraft/textures/entity/cow/cow_n.png", quarters(64, RED, RED, RED, RED))
    z.writestr("assets/minecraft/textures/entity/cow/cow_s.png", quarters(32, BLUE, BLUE, BLUE, BLUE))
print(root)
