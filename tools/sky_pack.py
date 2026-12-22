"""Writes a resource pack with a custom sky in OptiFine's format, for testing Ichor's custom skies.

    python -I tools/sky_pack.py <game directory>

The pack (resourcepacks/ichor-sky-test) has two layers in optifine/sky/world0: sky1, a box whose six faces are
coloured and numbered by their tile in the texture's 3 by 2 grid (always there, blend alpha, not rotating), and sky2, a
starry layer that fades in at dusk and out at dawn (blend add, rotating with the sun). It is also put first in the
game's options.txt, so the next start uses it. Needs Pillow.
"""
import json
import os
import sys

from PIL import Image, ImageDraw

game = sys.argv[1]
pack = os.path.join(game, "resourcepacks", "ichor-sky-test")
sky = os.path.join(pack, "assets", "minecraft", "optifine", "sky", "world0")
os.makedirs(sky, exist_ok=True)
with open(os.path.join(pack, "pack.mcmeta"), "w") as f:
    json.dump({"pack": {"pack_format": 1, "description": "Ichor custom sky test"}}, f)

size = 128
colours = [(200, 60, 60), (60, 200, 60), (60, 60, 200), (200, 200, 60), (200, 60, 200), (60, 200, 200)]
box = Image.new("RGBA", (size * 3, size * 2))
draw = ImageDraw.Draw(box)
for tile, colour in enumerate(colours):
    x, y = tile % 3 * size, tile // 3 * size
    draw.rectangle([x, y, x + size - 1, y + size - 1], fill=colour + (160,))
    draw.rectangle([x + 4, y + 4, x + size - 5, y + size - 5], outline=(255, 255, 255, 255), width=3)
    draw.text((x + size // 2 - 4, y + size // 2 - 6), str(tile), fill=(255, 255, 255, 255))
box.save(os.path.join(sky, "sky1.png"))
with open(os.path.join(sky, "sky1.properties"), "w") as f:
    f.write("source=./sky1.png\nblend=alpha\nrotate=false\n")

stars = Image.new("RGB", (size * 3, size * 2))
pixels = stars.load()
for i in range(400):
    pixels[(i * 7919) % (size * 3), (i * 104729) % (size * 2)] = (255, 255, 220)
stars.save(os.path.join(sky, "sky2.png"))
with open(os.path.join(sky, "sky2.properties"), "w") as f:
    f.write("startFadeIn=17:00\nendFadeIn=19:00\nendFadeOut=7:00\nblend=add\nrotate=true\n")

options = os.path.join(game, "options.txt")
lines = open(options).read().splitlines() if os.path.exists(options) else []
lines = [line for line in lines if not line.startswith("resourcePacks:")]
lines.append('resourcePacks:["ichor-sky-test"]')
with open(options, "w") as f:
    f.write("\n".join(lines) + "\n")
print("wrote", pack)
