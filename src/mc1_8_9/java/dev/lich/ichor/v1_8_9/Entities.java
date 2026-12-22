package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.EntityCulling;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.mixin.RenderAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.effect.EntityWeatherEffect;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;

/**
 * Which block entities {@code RenderGlobal.renderEntities} draws: the game takes them from the chunk sections its
 * culling found but doesn't test them against the frustum (every chest and sign in those sections, behind the camera
 * too); this does. Its entities are drawn from the same sections and tested already. Neither is drawn where no line of
 * sight reaches it ({@link EntityCulling}).
 */
public final class Entities {
    /** Whether the camera is the eye, where {@link EntityCulling} traces from (not in third person). */
    private static boolean tracing;
    /** The entity {@code renderEntities} is drawing, when {@link EntityCulling} found it hidden. */
    private static Entity hidden;
    private static boolean drawing;

    private Entities() {
    }

    /**
     * At the start of the frame's entities ({@code RenderGlobal.renderEntities}): the camera for {@link EntityCulling},
     * which is off in third person (it traces from the eye).
     */
    public static void frame(World world, Entity view, float partialTicks) {
        BakedChests.frame();
        Minecraft mc = Minecraft.getMinecraft();
        tracing = world != null && view != null && mc.gameSettings.thirdPersonView == 0;
        if (!tracing) {
            EntityCulling.reset();
            return;
        }
        double x = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
        double y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks + view.getEyeHeight();
        double z = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;
        int view16 = mc.gameSettings.renderDistanceChunks * 16;
        int blocks = Math.min(view16, (int) Math.ceil(Math.sqrt(Settings.blockEntityRangeSq(64 * 64))));
        int reach = Math.max(blocks, Math.min(view16, EntityCulling.ENTITY_DISTANCE));
        EntityCulling.frame(x, y, z, () -> Occluders.around(world, (int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4,
                reach / 16 + 1), blocks);
    }

    /**
     * Before {@code renderEntities} has the game draw an entity: whether a line of sight reaches it, as far as
     * {@link EntityCulling} found. Not for weather (lightning), entities the game draws beyond their box (it skips
     * their frustum test too: the dragon, a fishing line) or with a leash, which reaches the holder.
     */
    public static void begin(Entity entity) {
        hidden = tracing && culled(entity) ? entity : null;
        drawing = true;
    }

    public static void end() {
        hidden = null;
        drawing = false;
    }

    /** Whether {@code renderEntities} is drawing an entity. */
    public static boolean drawing() {
        return drawing;
    }

    private static boolean culled(Entity entity) {
        if (entity.ignoreFrustumCheck || entity instanceof EntityWeatherEffect
                || entity instanceof EntityLiving living && living.getLeashed()) {
            return false;
        }
        AxisAlignedBB box = entity.getEntityBoundingBox();
        return !EntityCulling.entityVisible(entity.getEntityId(), box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                entity.posX - entity.lastTickPosX, entity.posY - entity.lastTickPosY, entity.posZ - entity.lastTickPosZ);
    }

    /**
     * Whether the game is drawing this entity for {@code renderEntities} and it's hidden ({@link #begin}); never in the
     * outline pass (spectators' glowing players), which shows them through walls.
     */
    public static boolean hidden(Entity entity, boolean outlines) {
        return entity == hidden && !outlines;
    }

    /**
     * In place of a hidden entity's renderer ({@code RenderManager}'s {@code doRender} call, the entity's light and
     * position set up): only its name tag, which the game draws through walls (a sneaking player's not).
     */
    public static void drawHidden(Render<?> render, Entity entity, double x, double y, double z) {
        ((RenderAccessor) render).ichor$renderName(entity, x, y, z);
    }

    /**
     * Whether a block entity is drawn: one of the game's own, in a block's margin around its block, in the frustum and
     * not hidden behind solid blocks ({@link EntityCulling}). Not where its kind is turned off.
     */
    public static boolean blockEntity(TileEntity entity, ICamera camera) {
        if (!Settings.drawBlockEntity(entity.getClass())) {
            return false;
        }
        if (!(camera instanceof Frustum frustum) || !Settings.cullBlockEntity(entity.getClass())) {
            return true;
        }
        BlockPos pos = entity.getPos();
        return frustum.isBoxInFrustum(pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1, pos.getX() + 2, pos.getY() + 2, pos.getZ() + 2)
                && (!tracing || EntityCulling.blockVisible(pos.getX(), pos.getY(), pos.getZ()));
    }
}
