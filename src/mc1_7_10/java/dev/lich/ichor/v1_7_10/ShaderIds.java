package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.shaderpack.GameTextures;
import dev.lich.ichor.shaderpack.IdMap;
import dev.lich.ichor.shaderpack.ShaderPack;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The numbers a shader pack's programs know blocks, items and entities by: the pack's own ({@link IdMap}) for what its
 * files name, the game's for the rest, as OptiFine 1.8.9 gives them. Packs name
 * blocks by 1.8's block states, which 1.7.10 doesn't have: the properties they use are told from the metadata here.
 */
final class ShaderIds implements ShaderWorld.Game {
    static final ShaderIds INSTANCE = new ShaderIds();
    private static final int NONE = -1;
    private static final int BLOCKS = 4096;
    /** Iris': the item an item entity or a frame shows. */
    private static final String ITEM = "currentRenderedItemId";
    private static final List<String> COLORS = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "silver", "cyan", "purple", "blue", "brown", "green", "red", "black");
    private static final List<String> SLABS = List.of("stone", "sandstone", "wood_old", "cobblestone", "brick", "stone_brick",
            "nether_brick", "quartz");

    /** What each block state's vertices carry ({@code Terrain.blocks}); its low 16 bits are the block's id. */
    private int[] blocks = new int[0];
    private ShaderPack pack;
    private final Map<Item, Integer> items = new HashMap<>();
    private Map<String, Integer> entityIds = Map.of();
    private final Map<Class<?>, Integer> entities = new HashMap<>();

    private ShaderIds() {
    }

    @Override
    public int[] ids(ShaderPack pack) {
        int[] table = new int[BLOCKS << 4];
        for (int id = 0; id < BLOCKS; id++) {
            int type = Block.getBlockById(id).getRenderType();
            for (int meta = 0; meta < 16; meta++) {
                table[id << 4 | meta] = pack.unnamed(id) & 0xFFFF | (type & 0xFFF) << 16 | meta << 28;
            }
        }
        boolean[] given = new boolean[table.length];
        for (IdMap.Entry entry : pack.ids("block")) {
            for (String thing : entry.things().split(" ")) {
                match(thing, entry.id(), table, given);
            }
        }
        blocks = table;
        this.pack = pack;
        items.clear();
        for (IdMap.Entry entry : pack.ids("item")) {
            for (String name : entry.things().split(" ")) {
                Item item = (Item) Item.itemRegistry.getObject(name);
                if (item != null) {
                    items.putIfAbsent(item, entry.id());
                }
            }
        }
        entityIds = IdMap.entities(pack.ids("entity"));
        entities.clear();
        return table;
    }

    @Override
    public void rebuildChunks() {
        Minecraft.getMinecraft().renderGlobal.loadRenderers();
    }

    @Override
    public GameTextures.Maps maps(int texture) {
        return ShaderTextures.maps(texture);
    }

    @Override
    public int texture(String location) {
        return ShaderTextures.texture(location);
    }

    int item(Item item) {
        return items.getOrDefault(item, pack.unnamed(Item.getIdFromItem(item)));
    }

    /** {@code entityId} from here on, until {@link #drawn}. */
    static void drawing(Entity entity) {
        if (ShaderWorld.wants("entityId")) {
            ShaderWorld.thing("entityId", INSTANCE.entities.computeIfAbsent(entity.getClass(), type -> INSTANCE.entity(entity)));
        }
        if (ShaderWorld.wants(ITEM)) {
            ItemStack shown = entity instanceof EntityItem dropped ? dropped.getEntityItem()
                    : entity instanceof EntityItemFrame frame ? frame.getDisplayedItem() : null;
            if (shown != null && shown.getItem() != null) {
                ShaderWorld.thing(ITEM, INSTANCE.item(shown.getItem()));
            }
        }
    }

    /** {@code blockEntityId} from here on, until {@link #drawn}. */
    static void drawing(TileEntity entity) {
        if (ShaderWorld.wants("blockEntityId")) {
            ShaderWorld.thing("blockEntityId", INSTANCE.blockEntity(entity));
        }
    }

    static void drawn() {
        ShaderWorld.thing("entityId", NONE);
        ShaderWorld.thing("blockEntityId", NONE);
        ShaderWorld.thing(ITEM, 0);
    }

    private int entity(Entity entity) {
        int id = EntityList.getEntityID(entity);
        String name = entity instanceof EntityPlayer ? "player" : entity instanceof EntityLightningBolt ? "lightning_bolt" : EntityList.getEntityString(entity);
        Integer given = name == null ? null : entityIds.get(IdMap.entityName(name));
        if (given == null && id > 0) {
            given = entityIds.get(String.valueOf(id));
        }
        return given != null ? given : id > 0 ? id : NONE;
    }

    private int blockEntity(TileEntity entity) {
        // One drawn as an item is nowhere.
        Block block = entity.hasWorldObj() ? entity.getBlockType() : null;
        if (block == null) {
            return NONE;
        }
        int state = Block.getIdFromBlock(block) << 4 | entity.getBlockMetadata() & 15;
        return state < blocks.length ? (short) blocks[state] : NONE;
    }

    /** {@code [domain:]name} or a number, then {@code :property=value,value...} or {@code :metadata,metadata...}. */
    private static void match(String thing, int id, int[] table, boolean[] given) {
        String[] parts = thing.split(":");
        boolean domain = parts.length > 1 && !parts[1].isEmpty() && !parts[1].contains("=") && !Character.isDigit(parts[1].charAt(0));
        int parameters = domain ? 2 : 1;
        String name = domain ? parts[0] + ":" + parts[1] : parts[0];
        Block block = Block.getBlockFromName(name);
        if (block == null || block == Blocks.air) {
            return;
        }
        for (int meta = 0; meta < 16; meta++) {
            boolean matches = true;
            for (int i = parameters; i < parts.length && matches; i++) {
                int equals = parts[i].indexOf('=');
                String values = parts[i].substring(equals + 1);
                String value = equals < 0 ? String.valueOf(meta) : property(block, parts[i].substring(0, equals), meta);
                matches = value != null && List.of(values.split(",")).contains(value);
            }
            int state = Block.getIdFromBlock(block) << 4 | meta;
            if (matches && state < table.length && !given[state]) {
                given[state] = true;
                table[state] = table[state] & 0xFFFF0000 | id;
            }
        }
    }

    /** The value of one of 1.8's block state properties with this metadata, for those packs go by; null if not known. */
    private static String property(Block block, String name, int meta) {
        return switch (name) {
            case "half" -> {
                if (block == Blocks.double_plant || block == Blocks.wooden_door || block == Blocks.iron_door) {
                    yield (meta & 8) != 0 ? "upper" : "lower";
                }
                int top = block.getRenderType() == 10 ? 4 : 8; // stairs; slabs and trapdoors
                yield (meta & top) != 0 ? "top" : "bottom";
            }
            case "layers" -> String.valueOf((meta & 7) + 1);
            case "age" -> String.valueOf(meta);
            case "color" -> COLORS.get(meta);
            case "variant" -> block == Blocks.stone ? "stone" : block == Blocks.stone_slab || block == Blocks.double_stone_slab
                    ? SLABS.get(meta & 7) : null;
            default -> null;
        };
    }
}
