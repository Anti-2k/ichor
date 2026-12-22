package dev.lich.ichor.v1_8_9.pack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.Cit;
import dev.lich.ichor.pack.Formats;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockPart;
import net.minecraft.client.renderer.block.model.BlockPartFace;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.block.model.ItemModelGenerator;
import net.minecraft.client.renderer.block.model.ModelBlock;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelRotation;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemEnchantedBook;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagByte;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.nbt.NBTTagShort;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Custom item textures on 1.8.9 ({@link Cit}, as OptiFine on 1.8.9 draws them): read when the block atlas is loaded
 * while Custom Items is on, their textures (and the textures of the models they name) registered in it. Then: an item's
 * model ({@code model=}) where {@code ItemModelMesher.getItemModel} hands one out, its texture model (made from
 * {@code texture=} as the game makes item models from their textures) where {@code RenderItem.renderItem} draws it, the
 * enchantment glint layers in place of the game's glint, and armor textures and glints in {@code LayerArmorBase}.
 */
public final class Items {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static volatile Cit cit;
    /** model= models read (with their parents) when the atlas loaded, baked when first drawn. */
    private static final Map<String, ModelBlock> MODEL_BLOCKS = new HashMap<>();
    private static final Map<String, Boolean> GENERATED = new HashMap<>();
    private static final Map<Object, IBakedModel> BAKED = new HashMap<>();
    private static final Map<Object, Integer> WIDTHS = new HashMap<>();
    private static final IBakedModel NONE = new SimpleBakedModel(List.of(), List.of(), false, false, null, null);
    /** The state of the bow or rod the player holds, while {@code renderItemModelForEntity} draws it, or null. */
    private static String state;

    private Items() {
    }

    /** The block atlas is about to be stitched: the rules are read and their textures registered. */
    public static void load(TextureMap atlas, IResourceManager resources) {
        MODEL_BLOCKS.clear();
        GENERATED.clear();
        BAKED.clear();
        WIDTHS.clear();
        cit = null;
        if (!Options.CUSTOM_ITEMS.on()) {
            return;
        }
        Formats.Files files = Packs.resources(resources);
        Cit loaded = Cit.load(new Cit.Host() {
            @Override
            public int itemId(String name) {
                Item item = Item.getByNameOrId(name);
                return item == null ? -1 : Item.getIdFromItem(item);
            }

            @Override
            public int enchantmentId(String name) {
                Enchantment enchantment = Enchantment.getEnchantmentByLocation(name);
                return enchantment == null ? -1 : enchantment.effectId;
            }

            @Override
            public InputStream open(String path) {
                return files.open(path);
            }

            @Override
            public boolean has(String path) {
                return files.has(path);
            }

            @Override
            public PackFiles files() {
                return files.files();
            }
        });
        if (loaded == null) {
            return;
        }
        for (Cit.Rule rule : loaded.rules()) {
            if (rule.type == Cit.ITEM) {
                if (rule.texture != null) {
                    atlas.registerSprite(new ResourceLocation(Cit.Rule.sprite(rule.texture)));
                }
                for (String texture : rule.textures.values()) {
                    atlas.registerSprite(new ResourceLocation(Cit.Rule.sprite(texture)));
                }
            }
            if (rule.model != null) {
                model(atlas, resources, rule.model);
            }
        }
        cit = loaded;
    }

    /** Reads a model= model and its parents, and registers their textures. */
    private static void model(TextureMap atlas, IResourceManager resources, String name) {
        if (MODEL_BLOCKS.containsKey(name)) {
            return;
        }
        List<ModelBlock> chain = new ArrayList<>();
        Map<ResourceLocation, ModelBlock> parents = new HashMap<>();
        boolean generated = false;
        String path = name;
        for (int depth = 0; path != null && depth < 16; depth++) {
            ModelBlock block = read(resources, path);
            if (block == null) {
                if (depth == 0) {
                    LOG.warn("Ichor: custom items: no model {}", name);
                    MODEL_BLOCKS.put(name, null);
                    return;
                }
                break;
            }
            chain.add(block);
            ResourceLocation parent = block.getParentLocation();
            path = null;
            if (parent != null) {
                if (parent.getResourcePath().equals("builtin/generated")) {
                    generated = true;
                } else if (!parent.getResourcePath().startsWith("builtin/")) {
                    path = parent.getResourcePath();
                    parents.put(parent, null);
                }
            }
        }
        for (int i = 0; i + 1 < chain.size(); i++) {
            Map<ResourceLocation, ModelBlock> map = new HashMap<>();
            map.put(chain.get(i).getParentLocation(), chain.get(i + 1));
            chain.get(i).getParentFromMap(map);
        }
        ModelBlock leaf = chain.getFirst();
        List<String> textures = new ArrayList<>();
        if (generated) {
            for (String layer : ItemModelGenerator.LAYERS) {
                if (leaf.isTexturePresent(layer)) {
                    textures.add(leaf.resolveTextureName(layer));
                }
            }
        } else {
            for (BlockPart part : leaf.getElements()) {
                for (BlockPartFace face : part.mapFaces.values()) {
                    textures.add(leaf.resolveTextureName(face.texture));
                }
            }
        }
        textures.add(leaf.resolveTextureName("particle"));
        for (String texture : textures) {
            if (texture != null && !texture.isEmpty() && !texture.startsWith("#") && !texture.equals("missingno")) {
                atlas.registerSprite(new ResourceLocation(texture));
            }
        }
        MODEL_BLOCKS.put(name, leaf);
        GENERATED.put(name, generated);
    }

    /** A model's JSON with its paths resolved: the parent and textures relative to the file's folder. */
    private static ModelBlock read(IResourceManager resources, String path) {
        String file = path.startsWith("mcpatcher") || path.startsWith("optifine") ? path + ".json" : "models/" + path + ".json";
        try (Reader reader = new InputStreamReader(resources.getResource(new ResourceLocation(file)).getInputStream(), StandardCharsets.UTF_8)) {
            JsonObject json = new JsonParser().parse(reader).getAsJsonObject();
            String folder = Formats.folder(path);
            if (json.has("parent")) {
                json.addProperty("parent", fix(json.get("parent").getAsString(), folder));
            }
            if (json.has("textures")) {
                JsonObject textures = json.getAsJsonObject("textures");
                for (Map.Entry<String, JsonElement> entry : new ArrayList<>(textures.entrySet())) {
                    String value = entry.getValue().getAsString();
                    if (!value.startsWith("#")) {
                        textures.addProperty(entry.getKey(), fix(value, folder));
                    }
                }
            }
            ModelBlock block = ModelBlock.deserialize(json.toString());
            block.name = path;
            return block;
        } catch (Exception e) {
            return null;
        }
    }

    private static String fix(String value, String folder) {
        if (value.contains(":") && !value.startsWith("minecraft:")) {
            return value;
        }
        String v = value.startsWith("minecraft:") ? value.substring("minecraft:".length()) : value;
        v = Formats.fixPath(v, folder);
        if (v.endsWith(".json")) {
            v = v.substring(0, v.length() - 5);
        }
        if (v.endsWith(".png")) {
            v = v.substring(0, v.length() - 4);
        }
        return v;
    }

    private static IBakedModel bake(ModelBlock block, boolean generated) {
        TextureMap atlas = Minecraft.getMinecraft().getTextureMapBlocks();
        ModelBlock model = generated ? new ItemModelGenerator().makeItemModel(atlas, block) : block;
        if (model == null) {
            return NONE;
        }
        SimpleBakedModel.Builder builder = new SimpleBakedModel.Builder(model).setTexture(sprite(atlas, model.resolveTextureName("particle")));
        for (BlockPart part : model.getElements()) {
            for (Map.Entry<net.minecraft.util.EnumFacing, BlockPartFace> entry : part.mapFaces.entrySet()) {
                BlockPartFace face = entry.getValue();
                TextureAtlasSprite sprite = sprite(atlas, model.resolveTextureName(face.texture));
                BakedQuad quad = quad(part, face, sprite, entry.getKey());
                if (quad == null) {
                    return NONE;
                }
                if (face.cullFace == null) {
                    builder.addGeneralQuad(quad);
                } else {
                    builder.addFaceQuad(ModelRotation.X0_Y0.rotateFace(face.cullFace), quad);
                }
            }
        }
        return builder.makeBakedModel();
    }

    private static final FaceBakery BAKERY = new FaceBakery();
    private static Method makeQuad;
    private static Field from;
    private static Field to;

    /**
     * {@code FaceBakery.makeBakedQuad} of a part's face, unturned. By reflection: the part's corners are LWJGL 2
     * vectors, which the mod isn't compiled against (the game runs with them).
     */
    private static BakedQuad quad(BlockPart part, BlockPartFace face, TextureAtlasSprite sprite, net.minecraft.util.EnumFacing facing) {
        try {
            if (makeQuad == null) {
                for (Method m : FaceBakery.class.getDeclaredMethods()) {
                    if (m.getReturnType() == BakedQuad.class && m.getParameterCount() == 9 && m.getParameterTypes()[5] == ModelRotation.class) {
                        makeQuad = m;
                    }
                }
                List<Field> corners = new ArrayList<>();
                for (Field f : BlockPart.class.getDeclaredFields()) {
                    if (f.getType().getSimpleName().equals("Vector3f")) {
                        corners.add(f);
                    }
                }
                from = corners.get(0);
                to = corners.get(1);
                makeQuad.setAccessible(true);
                from.setAccessible(true);
                to.setAccessible(true);
            }
            return (BakedQuad) makeQuad.invoke(BAKERY, from.get(part), to.get(part), face, sprite, facing, ModelRotation.X0_Y0, part.partRotation,
                    false, part.shade);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Ichor: custom items: can't make a model's quads: {}", e.toString());
            return null;
        }
    }

    private static TextureAtlasSprite sprite(TextureMap atlas, String name) {
        return atlas.getAtlasSprite(new ResourceLocation(name).toString());
    }

    /** A generated item model of some layer textures (sprite names), as the game makes item models. */
    private static IBakedModel layers(String... sprites) {
        StringBuilder json = new StringBuilder("{\"parent\":\"builtin/generated\",\"textures\":{");
        for (int i = 0; i < sprites.length; i++) {
            json.append(i == 0 ? "" : ",").append("\"layer").append(i).append("\":\"").append(sprites[i]).append('"');
        }
        json.append("}}");
        return bake(ModelBlock.deserialize(json.toString()), true);
    }

    // ---- What the hooks ask.

    /** {@code ItemModelMesher.getItemModel}: the model= model of the stack's rule, or the game's. */
    public static IBakedModel fullModel(ItemStack stack, IBakedModel model) {
        Cit rules = cit;
        if (rules == null || stack == null || stack.getItem() == null) {
            return model;
        }
        Cit.Rule rule = rules.find(stack(stack), Cit.ITEM, NBT);
        if (rule == null || rule.model == null) {
            return model;
        }
        IBakedModel baked = BAKED.computeIfAbsent(rule.model, key -> {
            ModelBlock block = MODEL_BLOCKS.get(rule.model);
            return block == null ? NONE : bake(block, GENERATED.getOrDefault(rule.model, false));
        });
        return baked == NONE ? model : baked;
    }

    /** {@code RenderItem.renderItem} before it draws: the texture model of the stack's rule, or the model given. */
    public static IBakedModel textureModel(ItemStack stack, IBakedModel model) {
        Cit rules = cit;
        if (rules == null || stack == null || stack.getItem() == null || model.isGui3d() || model.isBuiltInRenderer()) {
            return model;
        }
        Cit.Rule rule = rules.find(stack(stack), Cit.ITEM, NBT);
        if (rule == null) {
            return model;
        }
        IBakedModel baked = null;
        if (state != null && rule.textures.containsKey("texture." + state)) {
            baked = BAKED.computeIfAbsent(List.of(rule, state), key -> layers(Cit.Rule.sprite(rule.texture(state))));
        }
        if (baked == null) {
            baked = BAKED.computeIfAbsent(rule, key -> textureModel(rule));
        }
        return baked == NONE ? model : baked;
    }

    private static IBakedModel textureModel(Cit.Rule rule) {
        if (rule.texture == null && rule.textures.isEmpty()) {
            return NONE;
        }
        if (rule.items != null && rule.items.length == 1) {
            Item item = Item.getItemById(rule.items[0]);
            if (item == net.minecraft.init.Items.potionitem && rule.damage != null && rule.damage.length > 0) {
                int m = rule.damage[0][0];
                String overlay = sprite(rule, "potion_overlay", "items/potion_overlay");
                String bottle = (m & 16384) != 0 ? sprite(rule, "potion_bottle_splash", "items/potion_bottle_splash")
                        : sprite(rule, "potion_bottle_drinkable", "items/potion_bottle_drinkable");
                return layers(overlay, bottle);
            }
            if (item instanceof ItemArmor armor && armor.getArmorMaterial() == ItemArmor.ArmorMaterial.LEATHER) {
                String t = switch (armor.armorType) {
                    case 0 -> "helmet";
                    case 1 -> "chestplate";
                    case 2 -> "leggings";
                    default -> "boots";
                };
                return layers(sprite(rule, "leather_" + t, "items/leather_" + t), sprite(rule, "leather_" + t + "_overlay", "items/leather_" + t + "_overlay"));
            }
        }
        if (rule.texture == null) {
            return NONE;
        }
        return layers(Cit.Rule.sprite(rule.texture));
    }

    private static String sprite(Cit.Rule rule, String key, String fallback) {
        String texture = rule.texture(key);
        return texture == null ? fallback : Cit.Rule.sprite(texture);
    }

    /** {@code renderItemModelForEntity} starts: the held bow's or rod's state, as the game picks its model. */
    public static void entityStarted(ItemStack stack, EntityLivingBase entity) {
        state = null;
        if (stack == null || !(entity instanceof EntityPlayer player)) {
            return;
        }
        Item item = stack.getItem();
        if (item == net.minecraft.init.Items.fishing_rod && player.fishEntity != null) {
            state = "fishing_rod_cast";
        } else if (item == net.minecraft.init.Items.bow && player.getItemInUse() != null) {
            int ticks = stack.getMaxItemUseDuration() - player.getItemInUseCount();
            state = ticks >= 18 ? "bow_pulling_2" : ticks > 13 ? "bow_pulling_1" : ticks > 0 ? "bow_pulling_0" : null;
        }
    }

    public static void entityDone() {
        state = null;
    }

    /** {@code RenderItem.renderEffect}: the enchantment rules' glint layers; true if they (or useGlint=false) replace the game's. */
    public static boolean glint(RenderItem renderer, ItemStack stack, IBakedModel model) {
        Cit rules = cit;
        if (rules == null) {
            return false;
        }
        List<Cit.Rule> layers = rules.glints(stack(stack), NBT);
        if (layers.isEmpty()) {
            return !rules.useGlint;
        }
        GlStateManager.depthMask(false);
        GlStateManager.depthFunc(514);
        GlStateManager.disableLighting();
        GlStateManager.matrixMode(5890);
        for (Cit.Rule rule : layers) {
            ResourceLocation texture = new ResourceLocation(Cit.Rule.location(rule.texture));
            Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
            float w = width(texture);
            blend(rule.blend);
            float offset = rule.speed * (float) (Minecraft.getSystemTime() % 3000L) / 3000.0F / 8.0F;
            GlStateManager.pushMatrix();
            GlStateManager.scale(w / 2, w / 2, w / 2);
            GlStateManager.translate(offset, 0.0F, 0.0F);
            GlStateManager.rotate(rule.rotation, 0.0F, 0.0F, 1.0F);
            renderer.renderModel(model, -1);
            GlStateManager.popMatrix();
        }
        GlStateManager.enableAlpha();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.matrixMode(5888);
        GlStateManager.enableLighting();
        GlStateManager.depthFunc(515);
        GlStateManager.depthMask(true);
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        return true;
    }

    /** {@code LayerArmorBase.renderLayer} binds an armor texture: the rule's for the slot (or overlay), or the game's. */
    public static ResourceLocation armorTexture(EntityLivingBase entity, int slot, boolean overlay, ResourceLocation vanilla) {
        Cit rules = cit;
        if (rules == null) {
            return vanilla;
        }
        ItemStack stack = entity.getCurrentArmor(slot - 1);
        if (stack == null || stack.getItem() == null) {
            return vanilla;
        }
        Cit.Rule rule = rules.find(stack(stack), Cit.ARMOR, NBT);
        if (rule == null) {
            return vanilla;
        }
        String texture;
        if (rule.textures.isEmpty()) {
            texture = rule.texture;
        } else {
            if (!(stack.getItem() instanceof ItemArmor armor)) {
                return vanilla;
            }
            String key = armor.getArmorMaterial().getName() + "_layer_" + (slot == 2 ? 2 : 1) + (overlay ? "_overlay" : "");
            texture = rule.texture(key);
            if (texture == null) {
                texture = rule.texture;
            }
        }
        return texture == null ? vanilla : new ResourceLocation(Cit.Rule.location(texture));
    }

    /** {@code LayerArmorBase.renderGlint}: the enchantment rules' armor glint; true if drawn (the game's is skipped). */
    public static boolean armorGlint(EntityLivingBase entity, int slot, ModelBase model, float limbSwing, float limbAmount, float age,
                                     float yaw, float pitch, float scale) {
        Cit rules = cit;
        if (rules == null) {
            return false;
        }
        ItemStack stack = entity.getCurrentArmor(slot - 1);
        if (stack == null) {
            return false;
        }
        List<Cit.Rule> layers = rules.glints(stack(stack), NBT);
        if (layers.isEmpty()) {
            return false;
        }
        GlStateManager.enableBlend();
        GlStateManager.depthFunc(514);
        GlStateManager.depthMask(false);
        for (Cit.Rule rule : layers) {
            ResourceLocation texture = new ResourceLocation(Cit.Rule.location(rule.texture));
            Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
            float w = width(texture);
            blend(rule.blend);
            GlStateManager.disableLighting();
            GlStateManager.matrixMode(5890);
            GlStateManager.loadIdentity();
            GlStateManager.rotate(rule.rotation, 0.0F, 0.0F, 1.0F);
            GlStateManager.scale(w / 8, w / 16, w / 8);
            float offset = rule.speed * (float) (Minecraft.getSystemTime() % 3000L) / 3000.0F / 8.0F;
            GlStateManager.translate(0.0F, offset, 0.0F);
            GlStateManager.matrixMode(5888);
            model.render(entity, limbSwing, limbAmount, age, yaw, pitch, scale);
        }
        GlStateManager.enableAlpha();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.matrixMode(5890);
        GlStateManager.loadIdentity();
        GlStateManager.matrixMode(5888);
        GlStateManager.enableLighting();
        GlStateManager.depthMask(true);
        GlStateManager.depthFunc(515);
        GlStateManager.disableBlend();
        return true;
    }

    /** A rule's blend mode, at full strength. */
    private static void blend(String mode) {
        if (mode.equals("replace")) {
            GlStateManager.enableAlpha();
            GlStateManager.disableBlend();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        } else {
            GlStateManager.disableAlpha();
            GlStateManager.enableBlend();
            switch (mode) {
                case "alpha" -> GlStateManager.blendFunc(770, 771);
                case "subtract" -> GlStateManager.blendFunc(775, 0);
                case "multiply" -> GlStateManager.blendFunc(774, 771);
                case "dodge" -> GlStateManager.blendFunc(1, 1);
                case "burn" -> GlStateManager.blendFunc(0, 769);
                case "screen" -> GlStateManager.blendFunc(1, 769);
                case "overlay" -> GlStateManager.blendFunc(774, 768);
                default -> GlStateManager.blendFunc(770, 1);
            }
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }
        GlStateManager.enableTexture2D();
    }

    /** A glint texture's width in pixels (16 if it can't be read), read once. */
    private static float width(ResourceLocation texture) {
        return WIDTHS.computeIfAbsent(texture, key -> {
            try (InputStream in = Minecraft.getMinecraft().getResourceManager().getResource(texture).getInputStream()) {
                return ImageIO.read(in).getWidth();
            } catch (Exception e) {
                return 16;
            }
        });
    }

    // ---- The stack and its NBT as the rules see them.

    private static Cit.Stack stack(ItemStack stack) {
        Cit.Stack s = new Cit.Stack();
        Item item = stack.getItem();
        s.id = Item.getIdFromItem(item);
        s.damage = stack.getItemDamage();
        s.maxDamage = stack.getMaxDamage();
        s.size = stack.stackSize;
        s.nbt = stack.getTagCompound();
        NBTTagList list = item instanceof ItemEnchantedBook book ? book.getEnchantments(stack) : stack.getEnchantmentTagList();
        if (list != null && list.tagCount() > 0) {
            int n = list.tagCount();
            s.enchantmentIds = new int[n];
            s.enchantmentLevels = new int[n];
            for (int i = 0; i < n; i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                s.enchantmentIds[i] = entry.getShort("id");
                s.enchantmentLevels[i] = entry.getShort("lvl");
            }
        }
        return s;
    }

    private static final Cit.Nbt NBT = new Cit.Nbt() {
        @Override
        public Object child(Object tag, String segment) {
            if (tag instanceof NBTTagCompound compound) {
                return compound.getTag(segment);
            }
            if (tag instanceof NBTTagList list) {
                if (segment.equals("count")) {
                    return list.tagCount();
                }
                int index = Formats.parseInt(segment, -1);
                return index >= 0 && index < list.tagCount() ? list.get(index) : null;
            }
            return null;
        }

        @Override
        public Collection<?> children(Object tag) {
            List<NBTBase> children = new ArrayList<>();
            if (tag instanceof NBTTagCompound compound) {
                for (String key : compound.getKeySet()) {
                    children.add(compound.getTag(key));
                }
                return children;
            }
            if (tag instanceof NBTTagList list) {
                for (int i = 0; i < list.tagCount(); i++) {
                    children.add(list.get(i));
                }
                return children;
            }
            return null;
        }

        @Override
        public String text(Object tag, boolean hexInt) {
            if (tag instanceof NBTTagString string) {
                return string.getString();
            }
            if (tag instanceof NBTTagInt i) {
                return hexInt ? Cit.hex(i.getInt()) : Integer.toString(i.getInt());
            }
            if (tag instanceof NBTTagByte b) {
                return Byte.toString(b.getByte());
            }
            if (tag instanceof NBTTagShort s) {
                return Short.toString(s.getShort());
            }
            if (tag instanceof NBTTagLong l) {
                return Long.toString(l.getLong());
            }
            if (tag instanceof NBTTagFloat f) {
                return Float.toString(f.getFloat());
            }
            if (tag instanceof NBTTagDouble d) {
                return Double.toString(d.getDouble());
            }
            return String.valueOf(tag);
        }
    };

}
