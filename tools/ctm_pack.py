"""Writes a resource pack with connected-texture rules in OptiFine's format, for testing Ichor's CTM.

    python -I tools/ctm_pack.py [<zip>]

The pack (default build/testpacks/ctm-test.zip) has a rule for each of 1.8.9's overlay methods and one for iron bars,
each on a block of its own, with tiles in loud colours whose pixels say which tile they are: stone gets `overlay`
from dirt next to it (tinted as grass), planks `overlay_ctm` (translucent layer), cobblestone `overlay_random`
(cutout), stone bricks `overlay_repeat` (2x2), bricks `overlay_fixed` (tinted as oak leaves), and iron bars
`horizontal`. 1.7.10 has no overlays, so there only the iron bars change. Use it with tools/scenes/ctm.txt. Needs
Pillow.
"""
import colorsys
import os
import sys
import zipfile
from io import BytesIO

from PIL import Image

out = sys.argv[1] if len(sys.argv) > 1 else os.path.join("build", "testpacks", "ctm-test.zip")
os.makedirs(os.path.dirname(out), exist_ok=True)
files = {"pack.mcmeta": b'{"pack":{"pack_format":1,"description":"Ichor CTM test"}}'}


def tile(index, count, hue, opaque=False):
    """A 16x16 tile: tile `index` of `count` shows a band at its own place and its index as a row of dots."""
    image = Image.new("RGBA", (16, 16), (0, 0, 0, 255 if opaque else 0))
    r, g, b = (int(c * 255) for c in colorsys.hsv_to_rgb((hue + index / max(count, 1) * 0.6) % 1, 0.9, 1))
    colour = (r, g, b, 255)
    # A band whose position and direction follow the index, so neighbouring tiles differ.
    for i in range(16):
        image.putpixel((i, index % 16), colour)
        image.putpixel((index * 3 % 16, i), colour)
    # The index in binary, as dots along the top row.
    for bit in range(6):
        if index >> bit & 1:
            image.putpixel((2 + bit * 2, 1), (255, 255, 255, 255))
    return image


def rule(name, properties, count, hue, opaque=False):
    folder = "assets/minecraft/mcpatcher/ctm/" + name + "/"
    files[folder + name + ".properties"] = properties.encode()
    for i in range(count):
        data = BytesIO()
        tile(i, count, hue, opaque).save(data, "PNG")
        files[folder + str(i) + ".png"] = data.getvalue()


rule("stone", "matchBlocks=stone\nmethod=overlay\ntiles=0-16\nconnectBlocks=dirt\ntintIndex=0\ntintBlock=grass\n", 17, 0.0)
rule("planks", "matchBlocks=planks\nmethod=overlay_ctm\ntiles=0-46\nlayer=translucent\n", 47, 0.3)
rule("cobblestone", "matchBlocks=cobblestone\nmethod=overlay_random\ntiles=0-3\nlayer=cutout\n", 4, 0.5)
rule("stonebrick", "matchBlocks=stonebrick\nmethod=overlay_repeat\nwidth=2\nheight=2\ntiles=0-3\n", 4, 0.7)
rule("brick", "matchBlocks=brick_block\nmethod=overlay_fixed\ntiles=0\ntintIndex=0\ntintBlock=leaves\n", 1, 0.15)
rule("iron_bars", "matchBlocks=101\nmethod=horizontal\ntiles=0-3\n", 4, 0.85)

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for path, data in sorted(files.items()):
        z.writestr(path, data)
print(out)
