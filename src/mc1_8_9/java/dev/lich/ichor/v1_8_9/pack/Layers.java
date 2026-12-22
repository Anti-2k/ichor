package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.pack.Ctm;
import net.minecraft.block.Block;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.util.Properties;

/**
 * Resource packs' block layers as OptiFine on 1.8.9 has them: {@code optifine/block.properties} puts blocks (by id;
 * metadata is ignored) in the solid, cutout, mipped cutout or translucent layer of the chunks, unless the block is an
 * opaque cube. Read on every resource reload; the chunk builder asks it which layer a block goes in
 * ({@code RenderChunkLayersVanillaMixin} on the block's layer, {@code RenderChunkLayersForgeMixin} on Forge's test of
 * each layer). No setting, as in OptiFine.
 */
public final class Layers {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final String[] KEYS = {"layer.solid", "layer.cutout", "layer.cutout_mipped", "layer.translucent"};
    private static final EnumWorldBlockLayer[] LAYERS = {EnumWorldBlockLayer.SOLID, EnumWorldBlockLayer.CUTOUT,
            EnumWorldBlockLayer.CUTOUT_MIPPED, EnumWorldBlockLayer.TRANSLUCENT};
    /** The layer per block id, or null when no pack has block.properties. */
    private static volatile EnumWorldBlockLayer[] byId;

    private Layers() {
    }

    public static void reload(IResourceManager resources) {
        Properties props = new Properties();
        try (InputStream in = resources.getResource(new ResourceLocation("optifine/block.properties")).getInputStream()) {
            props.load(in);
        } catch (Exception e) {
            byId = null;
            return;
        }
        EnumWorldBlockLayer[] table = new EnumWorldBlockLayer[4096];
        int count = 0;
        for (int i = 0; i < KEYS.length; i++) {
            String value = props.getProperty(KEYS[i]);
            if (value == null) {
                continue;
            }
            Ctm.MatchBlock[] blocks = ConnectedTextures.blocks(value);
            if (blocks == null) {
                continue;
            }
            for (Ctm.MatchBlock block : blocks) {
                if (block.id() < 0 || block.id() >= table.length) {
                    continue;
                }
                if (table[block.id()] != null && table[block.id()] != LAYERS[i]) {
                    LOG.warn("Ichor: block.properties: block {} in two layers, the later one taken", block.id());
                }
                if (table[block.id()] == null) {
                    count++;
                }
                table[block.id()] = LAYERS[i];
            }
        }
        LOG.info("Ichor: custom block layers: {} blocks", count);
        byId = count == 0 ? null : table;
    }

    /**
     * The alpha test of the terrain's cutout layers: the game's 0.5, or 0.1 while a pack moves blocks between layers,
     * so a translucent texture moved to a cutout layer is drawn as OptiFine draws it (stained glass, whose inside is
     * 40% opaque, comes out solid).
     */
    public static float alphaThreshold(float threshold) {
        return byId != null ? 0.1F : threshold;
    }

    /** The layer the block goes in: the pack's for a block that isn't an opaque cube, else the game's. */
    public static EnumWorldBlockLayer layer(Block block, EnumWorldBlockLayer layer) {
        EnumWorldBlockLayer custom = custom(block);
        return custom == null ? layer : custom;
    }

    /**
     * Forge's test of whether the block draws in a layer: a block with the pack's layer draws only in that one.
     */
    public static boolean canRender(Block block, EnumWorldBlockLayer layer, boolean original) {
        EnumWorldBlockLayer custom = custom(block);
        return custom == null ? original : layer == custom;
    }

    private static EnumWorldBlockLayer custom(Block block) {
        EnumWorldBlockLayer[] table = byId;
        if (table == null) {
            return null;
        }
        int id = Block.getIdFromBlock(block);
        EnumWorldBlockLayer custom = id >= 0 && id < table.length ? table[id] : null;
        return custom == null || block.isOpaqueCube() ? null : custom;
    }
}
