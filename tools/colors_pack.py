"""Writes a resource pack with custom colours in OptiFine's format, for testing Ichor's custom colours.

    python -I tools/colors_pack.py [<zip>]

The pack (default build/testpacks/colors-test.zip) sets loud colours, so each place that uses one shows it: sky0
(purple), fog0 (orange), underwater (red), water (green), pine (red) and birch (yellow) leaves, a palette for stone
(cyan, by id, which both versions read), redstone (blue to cyan by power), stems (magenta), mycelium particles, a green
overworld lightmap, and color.properties keys (lily pads red, yellow text magenta, the XP number and potions of
healing blue, creeper eggs magenta, white sheep red, fast clouds). 1.8.9 also reads colormap/custom: grass, tall grass
and double plants in one blue. Use it with tools/scenes/colors.txt. Needs Pillow.
"""
import os
import sys
import zipfile
from io import BytesIO

from PIL import Image

out = sys.argv[1] if len(sys.argv) > 1 else os.path.join("build", "testpacks", "colors-test.zip")
os.makedirs(os.path.dirname(out), exist_ok=True)
files = {}


def png(path, image):
    data = BytesIO()
    image.save(data, "PNG")
    files["assets/minecraft/" + path] = data.getvalue()


def solid(colour, size=(256, 256)):
    return Image.new("RGB", size, colour)


def ramp(width, start, end):
    image = Image.new("RGB", (width, 1))
    for x in range(width):
        t = x / max(1, width - 1)
        image.putpixel((x, 0), tuple(int(a + (b - a) * t) for a, b in zip(start, end)))
    return image


maps = "mcpatcher/colormap/"
png(maps + "sky0.png", solid((180, 90, 220)))
png(maps + "fog0.png", solid((240, 160, 60)))
png(maps + "underwater.png", solid((200, 30, 30)))
png(maps + "water.png", solid((40, 200, 60)))
png(maps + "pine.png", solid((220, 40, 40)))
png(maps + "birch.png", solid((230, 220, 40)))
png(maps + "stonepal.png", solid((60, 220, 220)))
png(maps + "redstone.png", ramp(16, (0, 0, 80), (60, 255, 255)))
png(maps + "stem.png", ramp(8, (80, 0, 80), (255, 0, 255)))
png(maps + "myceliumparticle.png", ramp(4, (255, 0, 0), (255, 120, 0)))
files["assets/minecraft/" + maps + "custom/grass.properties"] = (
    b"format=fixed\ncolor=3060ff\nblocks=grass tallgrass double_plant\n")

# Lightmap: rows 0-15 the sky light (columns: the sun), rows 16-31 block light (columns: flicker); greenish.
light = Image.new("RGB", (16, 32))
for x in range(16):
    for level in range(16):
        sky = level / 15 * (0.15 + 0.85 * x / 15)
        light.putpixel((x, level), (int(sky * 120), int(sky * 255), int(sky * 120)))
        block = level / 15 * 0.9
        light.putpixel((x, 16 + level), (int(block * 80), int(block * 200), int(block * 80)))
png("mcpatcher/lightmap/world0.png", light)

files["assets/minecraft/mcpatcher/color.properties"] = "\n".join([
    "lilypad=ff2020",
    "fog.nether=ff0000",
    "fog.end=00ff00",
    "sky.end=0000ff",
    "text.code.14=ff00ff",
    "text.code.30=400040",
    "text.xpbar=2020ff",
    "text.sign=2020ff",
    "potion.heal=2020ff",
    "egg.shell.Creeper=ff00ff",
    "egg.spots.Creeper=00ffff",
    "sheep.white=ff3030",
    "collar.red=3030ff",
    "map.grass=ff00ff",
    "palette.block.~/colormap/stonepal.png=1",
    "clouds=fast",
    "",
]).encode()
files["pack.mcmeta"] = b'{"pack": {"pack_format": 1, "description": "Ichor custom colours test"}}'

with zipfile.ZipFile(out, "w") as z:
    for name, data in sorted(files.items()):
        z.writestr(name, data)
print("wrote", out)
