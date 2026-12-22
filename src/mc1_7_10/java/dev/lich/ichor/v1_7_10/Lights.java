package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.DynamicLights;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Dynamic Lights on 1.7.10: collects the light sources among the client world's entities at the end of each client tick
 * ({@code MinecraftMixin}) for {@link DynamicLights}, and has the game rebuild the chunk sections around a source that
 * moved to another block, appeared or went out.
 */
public final class Lights {
    /** Sources further from the player than this are left out. */
    private static final double RANGE = 64;

    /** A source as it lit the chunks last: its block and level. */
    private record Lit(int x, int y, int z, int level) {
    }

    private static Map<Integer, Lit> lit = new HashMap<>();
    private static WorldClient litWorld;
    private static long ticks;

    private Lights() {
    }

    public static void tick(Minecraft mc) {
        WorldClient world = mc.theWorld;
        if (world != litWorld) {
            // A new world (or none): the old one's sections are gone with it.
            lit = new HashMap<>();
            litWorld = world;
        }
        if (world == null || mc.thePlayer == null || !DynamicLights.on()) {
            for (Lit old : lit.values()) {
                mark(mc, old);
            }
            lit = new HashMap<>();
            DynamicLights.publish(null, 0);
            return;
        }
        if (!DynamicLights.due(ticks++)) {
            return;
        }
        double[] sources = new double[32];
        int count = 0;
        Map<Integer, Lit> now = new HashMap<>();
        for (Object object : world.loadedEntityList) {
            Entity entity = (Entity) object;
            int level = level(entity);
            if (level <= 0 || entity.getDistanceSqToEntity(mc.thePlayer) > RANGE * RANGE) {
                continue;
            }
            AxisAlignedBB box = entity.boundingBox;
            double x = (box.minX + box.maxX) / 2;
            double y = (box.minY + box.maxY) / 2;
            double z = (box.minZ + box.maxZ) / 2;
            if (count * 4 == sources.length) {
                sources = Arrays.copyOf(sources, sources.length * 2);
            }
            sources[count * 4] = x;
            sources[count * 4 + 1] = y;
            sources[count * 4 + 2] = z;
            sources[count * 4 + 3] = level;
            count++;
            Lit current = new Lit((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), level);
            Lit old = lit.remove(entity.getEntityId());
            if (!current.equals(old)) {
                mark(mc, old);
                mark(mc, current);
            }
            now.put(entity.getEntityId(), current);
        }
        for (Lit old : lit.values()) {
            mark(mc, old);
        }
        lit = now;
        DynamicLights.publish(sources, count);
    }

    private static void mark(Minecraft mc, Lit lit) {
        if (lit != null && mc.renderGlobal != null) {
            int r = lit.level;
            mc.renderGlobal.markBlockRangeForRenderUpdate(lit.x - r, lit.y - r, lit.z - r, lit.x + r, lit.y + r, lit.z + r);
        }
    }

    /** The light level an entity gives off: burning, a blaze, or what it holds (or is, as an item on the ground). */
    private static int level(Entity entity) {
        if (entity.isBurning()) {
            return 15;
        } else if (entity instanceof EntityBlaze) {
            return 10;
        } else if (entity instanceof EntityItem item) {
            return level(item.getEntityItem());
        } else if (entity instanceof EntityLivingBase living) {
            return level(living.getHeldItem());
        }
        return 0;
    }

    private static int level(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return 0;
        }
        Item item = stack.getItem();
        if (item == Items.lava_bucket) {
            return 15;
        } else if (item == Items.blaze_rod) {
            return 10;
        } else if (item == Items.glowstone_dust || item == Items.blaze_powder || item == Items.magma_cream) {
            return 8;
        }
        // Blocks as items give their own light (torches, glowstone, jack o'lanterns, ...); other items null (1.8.9) or air.
        Block block = Block.getBlockFromItem(item);
        return block != null ? block.getLightValue() : 0;
    }
}
