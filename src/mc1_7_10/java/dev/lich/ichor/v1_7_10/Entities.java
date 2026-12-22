package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.EntityCulling;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.mixin.RendererLivingEntityAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.effect.EntityWeatherEffect;
import net.minecraft.world.World;
import dev.lich.ichor.v1_7_10.chunk.Culling;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

/**
 * Which entities and block entities {@code RenderGlobal.renderEntities} draws: only those in a chunk section the
 * occlusion culling walk found ({@link Culling}), and block entities only in the frustum, which the game doesn't test
 * them against (it draws every chest and sign within 64 blocks, behind the camera too); neither where no line of sight
 * reaches them ({@link EntityCulling}).
 */
public final class Entities {
    /** Whether the camera is the eye, where {@link EntityCulling} traces from (not in third person). */
    private static boolean tracing;
    /** The entity {@code renderEntities} is drawing, when {@link EntityCulling} found it hidden. */
    private static Entity hidden;
    private static boolean drawing;

    private Entities() {
    }

    /** The game's frustum test of an entity's box (or with Forge a block entity's), and the culling walk's. */
    public static boolean inView(boolean inFrustum, AxisAlignedBB box) {
        if (box.minX == Double.NEGATIVE_INFINITY) {
            // Forge's INFINITE_EXTENT_AABB, a sign's box among others: the frustum's planes have exact zeros when the
            // camera looks straight ahead (as at spawn), and 0 * infinity is NaN, which fails the game's test.
            return true;
        }
        return inFrustum && Culling.visible(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    /**
     * At the start of the frame's entities ({@code RenderGlobal.renderEntities}): the camera for {@link EntityCulling},
     * which is off in third person (it traces from the eye).
     */
    public static void frame(World world, EntityLivingBase view, float partialTicks) {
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
        AxisAlignedBB box = entity.boundingBox;
        return !EntityCulling.entityVisible(entity.getEntityId(), box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                entity.posX - entity.lastTickPosX, entity.posY - entity.lastTickPosY, entity.posZ - entity.lastTickPosZ);
    }

    /** Whether the game is drawing this entity for {@code renderEntities} and it's hidden ({@link #begin}). */
    public static boolean hidden(Entity entity) {
        return entity == hidden;
    }

    /**
     * In place of a hidden entity's renderer ({@code RenderManager}'s {@code doRender} call, the entity's light and
     * position set up): only its name tag, which the game draws through walls (a sneaking player's not).
     */
    public static void drawHidden(Render render, Entity entity, double x, double y, double z) {
        if (render instanceof RendererLivingEntity && entity instanceof EntityLivingBase living) {
            ((RendererLivingEntityAccessor) render).ichor$passSpecialRender(living, x, y, z);
        }
    }

    /**
     * Whether a block entity is drawn: one of the game's own, in a block's margin around its block, in view and not
     * hidden behind solid blocks ({@link EntityCulling}). Not where its kind is turned off.
     */
    public static boolean blockEntity(TileEntity entity, ICamera camera) {
        if (!Settings.drawBlockEntity(entity.getClass())) {
            return false;
        }
        if (!Settings.cullBlockEntity(entity.getClass())) {
            return true;
        }
        double minX = entity.xCoord - 1;
        double minY = entity.yCoord - 1;
        double minZ = entity.zCoord - 1;
        double maxX = entity.xCoord + 2;
        double maxY = entity.yCoord + 2;
        double maxZ = entity.zCoord + 2;
        return (!(camera instanceof Frustrum frustum) || frustum.isBoxInFrustum(minX, minY, minZ, maxX, maxY, maxZ))
                && Culling.visible(minX, minY, minZ, maxX, maxY, maxZ)
                && (!tracing || EntityCulling.blockVisible(entity.xCoord, entity.yCoord, entity.zCoord));
    }
}
