package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.shaderpack.GameTextures;
import dev.lich.ichor.shaderpack.IdMap;
import dev.lich.ichor.shaderpack.ShaderPack;
import dev.lich.ichor.pack.Ctm;
import dev.lich.ichor.v1_8_9.pack.ConnectedTextures;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * The numbers a shader pack's programs know blocks, items and entities by: the pack's own ({@link IdMap}) for what its
 * files name, the game's for the rest, as OptiFine 1.8.9 gives them.
 */
final class ShaderIds implements ShaderWorld.Game {
    static final ShaderIds INSTANCE = new ShaderIds();
    private static final int NONE = -1;
    private static final int BLOCKS = 4096;
    /** Iris': the item an item entity or a frame shows. */
    private static final String ITEM = "currentRenderedItemId";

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
            Ctm.MatchBlock[] matches = ConnectedTextures.blocks(entry.things(), true);
            for (Ctm.MatchBlock match : matches == null ? new Ctm.MatchBlock[0] : matches) {
                for (int meta = 0; meta < 16; meta++) {
                    int state = match.id() << 4 | meta;
                    if (state < table.length && (match.metas() == -1 || (match.metas() >> meta & 1) != 0) && !given[state]) {
                        given[state] = true;
                        table[state] = table[state] & 0xFFFF0000 | entry.id();
                    }
                }
            }
        }
        blocks = table;
        this.pack = pack;
        items.clear();
        for (IdMap.Entry entry : pack.ids("item")) {
            for (String name : entry.things().split(" ")) {
                Item item = Item.itemRegistry.getObject(new ResourceLocation(name));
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
}
