package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.Cit;
import dev.lich.ichor.pack.Formats;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemEnchantedBook;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Custom item textures on 1.7.10 ({@link Cit}, with the 1.8.9 format's results where the game allows): read when the
 * block atlas is loaded while Custom Items is on, the item rules' textures registered as icons in the atlas their items
 * draw from. Then an item's icon is swapped where the game asks for it ({@code ItemStack.getIconIndex},
 * {@code getItemIcon}, the render passes of {@code RenderItem}), the enchantment rules' glints are drawn in place of
 * the game's (held, dropped and in the GUI) with the texture matrix applied to the icon's atlas coordinates, and armor
 * textures and glints are swapped in the armor passes. {@code model=} has no counterpart here.
 */
public final class Items {
    private static final String[] MATERIALS = {"leather", "chainmail", "iron", "diamond", "gold"};
    private static volatile Cit cit;
    /** Per atlas (0 blocks, 1 items): texture name to icon. */
    private static final List<Map<String, IIcon>> ICONS = List.of(new HashMap<>(), new HashMap<>());
    private static final Map<ResourceLocation, Integer> WIDTHS = new HashMap<>();
    /** The stack {@code renderItemAndEffectIntoGUI} draws, for its glint. */
    private static ItemStack guiStack;
    /** An armor pass whose glint is ours: drawn after its model (and its overlay, with {@code overlay}). */
    private static int glintPass = -1;
    private static boolean glintOverlay;
    private static EntityLivingBase glintEntity;

    private Items() {
    }

    /** An atlas is loading (its icons registered): the rules are read with the block atlas, and their icons registered. */
    public static void load(TextureMap atlas, Map<String, TextureAtlasSprite> sprites, int type, IResourceManager resources) {
        if (type == 0) {
            ICONS.get(0).clear();
            ICONS.get(1).clear();
            WIDTHS.clear();
            cit = null;
            if (Options.CUSTOM_ITEMS.on()) {
                cit = read(resources);
            }
        }
        Cit rules = cit;
        if (rules == null || type > 1) {
            return;
        }
        for (Cit.Rule rule : rules.rules()) {
            if (rule.type != Cit.ITEM || rule.items == null || atlas(rule) != type) {
                continue;
            }
            if (rule.texture != null) {
                register(atlas, sprites, type, rule.texture);
            }
            for (String texture : rule.textures.values()) {
                register(atlas, sprites, type, texture);
            }
        }
    }

    /** The atlas a rule's items draw from: blocks when any of them is drawn from it. */
    private static int atlas(Cit.Rule rule) {
        for (int id : rule.items) {
            Item item = Item.getItemById(id);
            if (item != null && item.getSpriteNumber() == 0) {
                return 0;
            }
        }
        return 1;
    }

    private static void register(TextureMap atlas, Map<String, TextureAtlasSprite> sprites, int type, String texture) {
        Map<String, IIcon> icons = ICONS.get(type);
        if (icons.containsKey(texture)) {
            return;
        }
        String path = Cit.Rule.location(texture);
        String prefix = type == 0 ? "textures/blocks/" : "textures/items/";
        String name;
        if (path.startsWith(prefix)) {
            name = path.substring(prefix.length(), path.length() - ".png".length());
        } else if (path.startsWith("mcpatcher/") || path.startsWith("optifine/")) {
            // Loaded from its own path (ConnectedTextures.location).
            name = path.substring(0, path.length() - ".png".length());
        } else {
            return;
        }
        // The game's registerIcon refuses names with slashes (Forge's doesn't): those go in the atlas' map as the connected
        // textures' tiles do.
        icons.put(texture, name.indexOf('/') >= 0 ? sprites.computeIfAbsent(name, PackSprite::new) : atlas.registerIcon(name));
    }

    private static Cit read(IResourceManager resources) {
        Formats.Files files = Packs.resources(resources);
        return Cit.load(new Cit.Host() {
            @Override
            public int itemId(String name) {
                int id = Formats.parseInt(name, -1);
                if (id >= 0) {
                    return Item.getItemById(id) == null ? -1 : id;
                }
                Object item = Item.itemRegistry.getObject(name);
                return item instanceof Item i ? Item.getIdFromItem(i) : -1;
            }

            @Override
            public int enchantmentId(String name) {
                String n = name.toLowerCase(Locale.ROOT);
                if (n.startsWith("minecraft:")) {
                    n = n.substring("minecraft:".length());
                }
                return Cit.ENCHANTMENTS.getOrDefault(n, -1);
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
    }

    // ---- Icons.

    /** The icon to draw a stack's render pass with: its rule's, or {@code original}. */
    public static IIcon icon(ItemStack stack, int pass, EntityLivingBase holder, IIcon original) {
        Cit rules = cit;
        if (rules == null || stack == null || stack.getItem() == null) {
            return original;
        }
        Cit.Rule rule = rules.find(stack(stack), Cit.ITEM, NBT);
        if (rule == null) {
            return original;
        }
        String texture = texture(rule, stack, pass, state(stack, holder));
        if (texture == null) {
            return original;
        }
        IIcon icon = ICONS.get(stack.getItemSpriteNumber() == 0 ? 0 : 1).get(texture);
        return icon == null ? original : icon;
    }

    /** Which of a rule's textures is drawn for a pass (potions and leather armor by layer, bows and rods by state). */
    private static String texture(Cit.Rule rule, ItemStack stack, int pass, String state) {
        if (rule.items.length == 1) {
            Item item = stack.getItem();
            if (item == net.minecraft.init.Items.potionitem && rule.damage != null && rule.damage.length > 0) {
                if (pass == 0) {
                    return rule.texture("potion_overlay");
                }
                return (rule.damage[0][0] & 16384) != 0 ? rule.texture("potion_bottle_splash") : rule.texture("potion_bottle_drinkable");
            }
            if (item instanceof ItemArmor armor && armor.getArmorMaterial() == ItemArmor.ArmorMaterial.CLOTH) {
                String t = switch (armor.armorType) {
                    case 0 -> "helmet";
                    case 1 -> "chestplate";
                    case 2 -> "leggings";
                    default -> "boots";
                };
                return pass == 0 ? rule.texture("leather_" + t) : rule.texture("leather_" + t + "_overlay");
            }
        }
        if (state != null && rule.texture(state) != null) {
            return rule.texture(state);
        }
        return rule.texture;
    }

    /** The state of a bow or rod a player holds, as {@code EntityPlayer.getItemIcon} picks its icon. */
    private static String state(ItemStack stack, EntityLivingBase holder) {
        if (!(holder instanceof EntityPlayer player)) {
            return null;
        }
        Item item = stack.getItem();
        if (item == net.minecraft.init.Items.fishing_rod && player.fishEntity != null) {
            return "fishing_rod_cast";
        }
        if (item == net.minecraft.init.Items.bow && player.getItemInUse() != null) {
            int ticks = stack.getMaxItemUseDuration() - player.getItemInUseCount();
            return ticks >= 18 ? "bow_pulling_2" : ticks > 13 ? "bow_pulling_1" : ticks > 0 ? "bow_pulling_0" : null;
        }
        return null;
    }

    // ---- Glints.

    /**
     * Where the game draws a held or dropped item's glint (after {@code renderItemIn2D} of {@code icon}): the rules'
     * layers, drawn the same way with each layer's texture matrix on the icon's atlas coordinates. True if they (or
     * {@code useGlint=false}) replace the game's glint.
     */
    public static boolean glint2D(ItemStack stack, IIcon icon) {
        Cit rules = cit;
        if (rules == null || stack == null) {
            return false;
        }
        List<Cit.Rule> layers = rules.glints(stack(stack), NBT);
        if (layers.isEmpty() || icon == null) {
            return layers.isEmpty() ? !rules.useGlint : false;
        }
        GL11.glDepthFunc(514);
        GL11.glDisable(2896);
        GL11.glMatrixMode(5890);
        for (Cit.Rule rule : layers) {
            float w = bind(rule);
            blend(rule.blend);
            GL11.glPushMatrix();
            matrix(rule, w);
            ItemRenderer.renderItemIn2D(Tessellator.instance, icon.getMaxU(), icon.getMinV(), icon.getMinU(), icon.getMaxV(), icon.getIconWidth(),
                    icon.getIconHeight(), 0.0625F);
            GL11.glPopMatrix();
        }
        done();
        GL11.glDisable(3042);
        Minecraft.getMinecraft().getTextureManager().bindTexture(Minecraft.getMinecraft().getTextureManager().getResourceLocation(stack.getItemSpriteNumber()));
        return true;
    }

    public static void guiStarted(ItemStack stack) {
        guiStack = stack;
    }

    public static void guiDone() {
        guiStack = null;
    }

    /**
     * {@code RenderItem.renderGlint} for the stack {@code renderItemAndEffectIntoGUI} draws (its rectangle is the
     * item's grown by 2): the rules' layers over the item's icon. True if they (or {@code useGlint=false}) replace it.
     */
    public static boolean glintGui(int x, int y, float z) {
        Cit rules = cit;
        ItemStack stack = guiStack;
        if (rules == null || stack == null) {
            return false;
        }
        List<Cit.Rule> layers = rules.glints(stack(stack), NBT);
        IIcon icon = stack.getIconIndex();
        if (layers.isEmpty() || icon == null) {
            return layers.isEmpty() ? !rules.useGlint : false;
        }
        int left = x + 2;
        int top = y + 2;
        GL11.glMatrixMode(5890);
        for (Cit.Rule rule : layers) {
            float w = bind(rule);
            blend(rule.blend);
            GL11.glPushMatrix();
            matrix(rule, w);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            t.addVertexWithUV(left, top + 16, z, icon.getMinU(), icon.getMaxV());
            t.addVertexWithUV(left + 16, top + 16, z, icon.getMaxU(), icon.getMaxV());
            t.addVertexWithUV(left + 16, top, z, icon.getMaxU(), icon.getMinV());
            t.addVertexWithUV(left, top, z, icon.getMinU(), icon.getMinV());
            t.draw();
            GL11.glPopMatrix();
        }
        done();
        return true;
    }

    /** The item glint matrix: S(w/2) T(offset, 0) R(rotation). */
    private static void matrix(Cit.Rule rule, float w) {
        GL11.glScalef(w / 2, w / 2, w / 2);
        GL11.glTranslatef(offset(rule), 0.0F, 0.0F);
        GL11.glRotatef(rule.rotation, 0.0F, 0.0F, 1.0F);
    }

    private static float offset(Cit.Rule rule) {
        return rule.speed * (float) (Minecraft.getSystemTime() % 3000L) / 3000.0F / 8.0F;
    }

    /** The state after the glint layers. */
    private static void done() {
        GL11.glEnable(3008);
        GL11.glEnable(3042);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glMatrixMode(5888);
        GL11.glEnable(2896);
        GL11.glDepthFunc(515);
    }

    private static float bind(Cit.Rule rule) {
        ResourceLocation texture = new ResourceLocation(Cit.Rule.location(rule.texture));
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        return WIDTHS.computeIfAbsent(texture, key -> {
            try (InputStream in = Minecraft.getMinecraft().getResourceManager().getResource(texture).getInputStream()) {
                return ImageIO.read(in).getWidth();
            } catch (Exception e) {
                return 16;
            }
        });
    }

    /** A rule's blend mode, at full strength. */
    private static void blend(String mode) {
        if (mode.equals("replace")) {
            GL11.glEnable(3008);
            GL11.glDisable(3042);
        } else {
            GL11.glDisable(3008);
            GL11.glEnable(3042);
            switch (mode) {
                case "alpha" -> GL11.glBlendFunc(770, 771);
                case "subtract" -> GL11.glBlendFunc(775, 0);
                case "multiply" -> GL11.glBlendFunc(774, 771);
                case "dodge" -> GL11.glBlendFunc(1, 1);
                case "burn" -> GL11.glBlendFunc(0, 769);
                case "screen" -> GL11.glBlendFunc(1, 769);
                case "overlay" -> GL11.glBlendFunc(774, 768);
                default -> GL11.glBlendFunc(770, 1);
            }
        }
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glEnable(3553);
    }

    // ---- Armor.

    /** An armor pass (0 helmet .. 3 boots) binds its texture: the rule's for the layer (or overlay), or the game's. */
    public static ResourceLocation armorTexture(EntityLivingBase entity, int pass, boolean overlay, ResourceLocation vanilla) {
        Cit rules = cit;
        if (rules == null || pass < 0 || pass > 3) {
            return vanilla;
        }
        ItemStack stack = entity.getEquipmentInSlot(4 - pass);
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
            String material = armor.renderIndex >= 0 && armor.renderIndex < MATERIALS.length ? MATERIALS[armor.renderIndex] : "";
            texture = rule.texture(material + "_layer_" + (pass == 2 ? 2 : 1) + (overlay ? "_overlay" : ""));
            if (texture == null) {
                texture = rule.texture;
            }
        }
        return texture == null ? vanilla : new ResourceLocation(Cit.Rule.location(texture));
    }

    /**
     * {@code RendererLivingEntity.doRender} asked an armor pass: an enchanted one (15 in the low bits) whose glint is
     * ours comes back without them, so the game draws none, and ours is drawn after the pass's model.
     */
    public static int armorPass(EntityLivingBase entity, int pass, int result) {
        glintPass = -1;
        Cit rules = cit;
        if (rules == null || result <= 0 || (result & 15) != 15 || pass < 0 || pass > 3) {
            return result;
        }
        ItemStack stack = entity.getEquipmentInSlot(4 - pass);
        if (stack == null || rules.glints(stack(stack), NBT).isEmpty()) {
            return result;
        }
        glintPass = pass;
        glintEntity = entity;
        glintOverlay = (result & 240) == 16;
        return result & ~15 | 1;
    }

    /** A pass's model has been drawn ({@code overlay}: its second draw, after the overlay texture). */
    public static void armorDrawn(ModelBase model, Entity entity, boolean overlay, float limbSwing, float limbAmount, float age, float yaw,
                                  float pitch, float scale) {
        if (glintPass < 0 || entity != glintEntity || overlay != glintOverlay) {
            return;
        }
        int pass = glintPass;
        glintPass = -1;
        ItemStack stack = glintEntity.getEquipmentInSlot(4 - pass);
        Cit rules = cit;
        if (stack == null || rules == null) {
            return;
        }
        List<Cit.Rule> layers = rules.glints(stack(stack), NBT);
        GL11.glEnable(3042);
        GL11.glDepthFunc(514);
        GL11.glDepthMask(false);
        for (Cit.Rule rule : layers) {
            float w = bind(rule);
            blend(rule.blend);
            GL11.glDisable(2896);
            GL11.glMatrixMode(5890);
            GL11.glLoadIdentity();
            GL11.glRotatef(rule.rotation, 0.0F, 0.0F, 1.0F);
            GL11.glScalef(w / 8, w / 16, w / 8);
            GL11.glTranslatef(0.0F, offset(rule), 0.0F);
            GL11.glMatrixMode(5888);
            model.render(entity, limbSwing, limbAmount, age, yaw, pitch, scale);
        }
        GL11.glEnable(3008);
        GL11.glEnable(3042);
        GL11.glBlendFunc(770, 771);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glMatrixMode(5890);
        GL11.glLoadIdentity();
        GL11.glMatrixMode(5888);
        GL11.glEnable(2896);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(515);
        GL11.glDisable(3042);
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
        NBTTagList list = item instanceof ItemEnchantedBook book ? book.func_92110_g(stack) : stack.getEnchantmentTagList();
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
                return index >= 0 && index < list.tagCount() ? list.tagList.get(index) : null;
            }
            return null;
        }

        @Override
        public Collection<?> children(Object tag) {
            List<Object> children = new ArrayList<>();
            if (tag instanceof NBTTagCompound compound) {
                for (Object key : compound.func_150296_c()) {
                    children.add(compound.getTag((String) key));
                }
                return children;
            }
            if (tag instanceof NBTTagList list) {
                children.addAll(list.tagList);
                return children;
            }
            return null;
        }

        @Override
        public String text(Object tag, boolean hexInt) {
            if (tag instanceof NBTTagString string) {
                return string.func_150285_a_();
            }
            if (tag instanceof NBTTagInt i) {
                return hexInt ? Cit.hex(i.func_150287_d()) : Integer.toString(i.func_150287_d());
            }
            if (tag instanceof NBTBase.NBTPrimitive p) {
                return switch (p.getId()) {
                    case 1 -> Byte.toString(p.func_150290_f());
                    case 2 -> Short.toString(p.func_150289_e());
                    case 4 -> Long.toString(p.func_150291_c());
                    case 5 -> Float.toString(p.func_150288_h());
                    case 6 -> Double.toString(p.func_150286_g());
                    default -> String.valueOf(tag);
                };
            }
            return String.valueOf(tag);
        }
    };
}
