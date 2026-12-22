"""Writes a resource pack with OptiFine's phase 5 formats, for testing Ichor against OptiFine.

    python -I tools/phase5_pack.py [<zip>]

The pack (default build/testpacks/phase5-test.zip) takes its base images from the 1.8.9 client jar in Lich's cache
(../lich/run/cache/versions/1.8.9/1.8.9.jar) and has:
- an HD font (mcpatcher/font/ascii.png, 256 pixels, every other column of each letter cleared) with ascii.properties
  (A wider, blend on);
- a custom animation of the normal button in textures/gui/widgets.png (red and blue, a second each);
- random pigs (mcpatcher/mob/pig/pig2.png red, pig3.png blue) and a cow named Bessie (mcpatcher/mob/cow/cow.properties,
  green);
- a main menu panorama (optifine/gui/background0, the vanilla faces tinted magenta, few blur passes, a red overlay),
  always picked (the game's own folder has weight 0);
- a loading screen background for the overworld (optifine/gui/loading/background0.png, a red and yellow checker);
- custom items (mcpatcher/cit): a red diamond sword, a blue stick named Magic, a green glint for Sharpness and
  Protection, a red iron armor layer;
- a custom GUI: the creative inventory's item tabs red (optifine/gui/container/creative.properties);
- block layers (1.8.9): stained glass as cutout (optifine/block.properties);
- emissive textures (1.8.9): diamond ore's diamonds (optifine/emissive.properties, diamond_ore_e.png);
- a custom entity model (1.8.9): a blue creeper with a big turned head, a hat and a box on a leg (optifine/cem).
Use it with tools/scenes/phase5.txt. Needs Pillow.
"""
import json
import os
import sys
import zipfile
from io import BytesIO

from PIL import Image

out = sys.argv[1] if len(sys.argv) > 1 else os.path.join("build", "testpacks", "phase5-test.zip")
os.makedirs(os.path.dirname(out), exist_ok=True)
jar = zipfile.ZipFile(os.path.join("..", "lich", "run", "cache", "versions", "1.8.9", "1.8.9.jar"))
files = {"pack.mcmeta": b'{"pack":{"pack_format":1,"description":"Ichor phase 5 test"}}'}


def vanilla(path):
    return Image.open(BytesIO(jar.read("assets/minecraft/" + path))).convert("RGBA")


def png(path, image):
    data = BytesIO()
    image.save(data, "PNG")
    files["assets/minecraft/" + path] = data.getvalue()


def text(path, value):
    files["assets/minecraft/" + path] = value.encode()


def tint(image, colour):
    r0, g0, b0 = colour
    result = image.copy()
    pixels = result.load()
    for y in range(result.height):
        for x in range(result.width):
            r, g, b, a = pixels[x, y]
            pixels[x, y] = (r * r0 // 255, g * g0 // 255, b * b0 // 255, a)
    return result


# HD font: the vanilla page at twice the size, every other column cleared, so it looks striped.
ascii_page = vanilla("textures/font/ascii.png").resize((256, 256), Image.NEAREST)
pixels = ascii_page.load()
for y in range(256):
    for x in range(1, 256, 2):
        pixels[x, y] = (0, 0, 0, 0)
png("mcpatcher/font/ascii.png", ascii_page)
text("mcpatcher/font/ascii.properties", "width.65=10\nblend=true\n")

# Custom animation: the normal button (0, 66, 200x20 in widgets.png) red, then blue.
widgets = vanilla("textures/gui/widgets.png")
# OptiFine animates a texture only if the pack with the animation has the texture too.
png("textures/gui/widgets.png", widgets)
button = widgets.crop((0, 66, 200, 86))
strip = Image.new("RGBA", (200, 40))
strip.paste(tint(button, (255, 80, 80)), (0, 0))
strip.paste(tint(button, (80, 80, 255)), (0, 20))
png("mcpatcher/anim/button.png", strip)
text("mcpatcher/anim/button.properties", "from=./button.png\nto=textures/gui/widgets.png\nx=0\ny=66\nw=200\nh=20\nduration=20\n")

# Random mobs.
pig = vanilla("textures/entity/pig/pig.png")
png("mcpatcher/mob/pig/pig2.png", tint(pig, (255, 60, 60)))
png("mcpatcher/mob/pig/pig3.png", tint(pig, (60, 60, 255)))
cow = vanilla("textures/entity/cow/cow.png")
png("mcpatcher/mob/cow/cow2.png", tint(cow, (60, 255, 60)))
text("mcpatcher/mob/cow/cow.properties", "skins.1=2\nname.1=Bessie\nskins.2=1\n")

# Panorama: weight 0 for the game's own folder (optifine/gui/background.properties), so background0 is always picked.
for i in range(6):
    png("optifine/gui/background0/panorama_%d.png" % i, tint(vanilla("textures/gui/title/background/panorama_%d.png" % i), (255, 60, 255)))
text("optifine/gui/background.properties", "weight=0\n")
text("optifine/gui/background0/background.properties",
     "weight=1\nblur1=8\noverlay1.top=00000000\noverlay1.bottom=00000000\noverlay2.top=40FF0000\noverlay2.bottom=80000000\n")

# Loading screen: a checker, 4 times the size of a 16 pixel tile.
checker = Image.new("RGBA", (16, 16))
for y in range(16):
    for x in range(16):
        checker.putpixel((x, y), (220, 40, 40, 255) if (x // 8 + y // 8) % 2 == 0 else (240, 220, 40, 255))
png("optifine/gui/loading/background0.png", checker)
text("optifine/gui/loading/loading.properties", "scaleMode=fixed\nscale=4\n")

# Custom items: a red diamond sword, a blue stick named Magic, a green glint for Sharpness, a red iron chestplate.
png("mcpatcher/cit/sword_red.png", tint(vanilla("textures/items/diamond_sword.png"), (255, 60, 60)))
text("mcpatcher/cit/sword.properties", "type=item\nitems=diamond_sword\ntexture=sword_red\n")
png("mcpatcher/cit/stick_blue.png", tint(vanilla("textures/items/stick.png"), (60, 60, 255)))
text("mcpatcher/cit/magic.properties", "type=item\nitems=stick\nnbt.display.Name=Magic\ntexture=stick_blue\n")
glint = Image.new("RGBA", (16, 16))
for y in range(16):
    for x in range(16):
        glint.putpixel((x, y), (0, 255 if (x + y) % 8 < 4 else 60, 0, 255))
png("mcpatcher/cit/glint_green.png", glint)
text("mcpatcher/cit/glint.properties", "type=enchantment\nenchantmentIDs=sharpness protection\ntexture=glint_green\nblend=add\nspeed=1\nrotation=10\n")
png("mcpatcher/cit/iron_red.png", tint(vanilla("textures/models/armor/iron_layer_1.png"), (255, 60, 60)))
text("mcpatcher/cit/armor.properties", "type=armor\nitems=iron_chestplate iron_helmet\ntexture.iron_layer_1=iron_red\n")

# Custom GUIs: the creative inventory's item tab red.
png("optifine/gui/container/tab_red.png", tint(vanilla("textures/gui/container/creative_inventory/tab_items.png"), (255, 90, 90)))
png("optifine/gui/container/tab_red_search.png", tint(vanilla("textures/gui/container/creative_inventory/tab_item_search.png"), (255, 90, 90)))
text("optifine/gui/container/creative.properties",
     "container=creative\ntexture.container/creative_inventory/tab_items=tab_red\n"
     "texture.container/creative_inventory/tab_item_search=tab_red_search\n")

# Block layers (1.8.9): stained glass drawn as cutout, not blended.
text("optifine/block.properties", "layer.cutout=minecraft:stained_glass\n")

# Emissive textures (1.8.9): diamond ore's diamonds glow.
text("optifine/emissive.properties", "suffix.emissive=_e\n")
ore = vanilla("textures/blocks/diamond_ore.png")
stone = vanilla("textures/blocks/stone.png")
glow = Image.new("RGBA", ore.size)
for y in range(ore.height):
    for x in range(ore.width):
        if ore.getpixel((x, y)) != stone.getpixel((x, y)):
            glow.putpixel((x, y), ore.getpixel((x, y)))
png("textures/blocks/diamond_ore_e.png", glow)

# Custom entity models (1.8.9): a blue creeper with a big head turned 30 degrees (an animation that also names an
# entity parameter), a hat on its body (attached, with a submodel and a flat sprite) and a box with per-face UVs on a leg.
png("optifine/cem/creeper_blue.png", tint(vanilla("textures/entity/creeper/creeper.png"), (90, 90, 255)))
text("optifine/cem/creeper.jem", json.dumps({
    "texture": "creeper_blue",
    "textureSize": [64, 32],
    "models": [
        {"part": "head", "id": "big_head",
         "boxes": [{"textureOffset": [0, 0], "coordinates": [-6, -12, -6, 12, 12, 12]}],
         "animations": [{"this.ry": "torad(30) + limb_swing * 0", "this.ty": "if(is_child, 2, 0)"}]},
        {"part": "body", "attach": True, "id": "hat",
         "submodels": [{"id": "brim", "translate": [0, -16, 0],
                        "boxes": [{"textureOffset": [16, 16], "coordinates": [-7, 0, -7, 14, 1, 14]}],
                        "sprites": [{"textureOffset": [0, 0], "coordinates": [-4, -8, 0, 8, 8, 1]}]}]},
        {"part": "leg1", "attach": True,
         "boxes": [{"uvNorth": [0, 0, 8, 8], "uvSouth": [8, 8, 16, 16], "uvUp": [16, 16, 20, 20],
                    "coordinates": [-1, 2, -6, 2, 2, 4]}]},
    ]}, indent=1))

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for path, data in sorted(files.items()):
        z.writestr(path, data)
print(out)
