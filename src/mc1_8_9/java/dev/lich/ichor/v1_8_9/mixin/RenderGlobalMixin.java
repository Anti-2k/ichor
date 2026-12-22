package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.v1_8_9.Clouds;
import dev.lich.ichor.v1_8_9.Draws;
import dev.lich.ichor.v1_8_9.Entities;
import dev.lich.ichor.v1_8_9.Sections;
import dev.lich.ichor.v1_8_9.Sky;
import dev.lich.ichor.v1_8_9.chunk.Builds;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.objectweb.asm.Opcodes;

import java.util.Set;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The sky and the clouds: fancy clouds from the cached mesh ({@link Clouds}), the cloud height, and the Sky, Sun &
 * Moon and Stars settings; resource packs' sky and particle colours ({@link Colors}); and Chunk Culling, which
 * turns off the game's own; block entities in the sections drawn tested against the frustum ({@link Entities}).
 */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    @Shadow
    private WorldClient theWorld;
    @Shadow
    private int glSkyList;
    @Shadow
    private int glSkyList2;
    @Shadow
    private VertexBuffer skyVBO;
    @Shadow
    private VertexBuffer sky2VBO;
    @Shadow
    @Final
    private Minecraft mc;

    @ModifyExpressionValue(method = "renderSky(FI)V", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getSkyColor(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/util/Vec3;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getSkyColor(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/util/Vec3;")})
    private Vec3 ichor$skyColor(Vec3 color) {
        return Colors.sky(color, theWorld, mc.getRenderViewEntity());
    }

    @WrapOperation(method = "renderSkyEnd", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WorldRenderer;color(IIII)Lnet/minecraft/client/renderer/WorldRenderer;"))
    private WorldRenderer ichor$endSkyColor(WorldRenderer buffer, int r, int g, int b, int a, Operation<WorldRenderer> original) {
        return Colors.endSky(buffer, r, g, b, a);
    }

    @Inject(method = "spawnEntityFX", at = @At("RETURN"))
    private void ichor$particleColor(int type, boolean ignoreRange, double x, double y, double z, double dx, double dy, double dz,
                                        int[] parameters, CallbackInfoReturnable<EntityFX> cir) {
        Colors.particle(type, cir.getReturnValue(), x, y, z);
    }

    @Inject(method = "renderCloudsFancy", at = @At("HEAD"), cancellable = true)
    private void ichor$cachedClouds(float partialTicks, int pass, CallbackInfo ci) {
        if (Clouds.renderFancy((RenderGlobal) (Object) this, partialTicks, pass)) {
            ci.cancel();
        }
    }

    @Inject(method = "loadRenderers", at = @At("HEAD"))
    private void ichor$reset(CallbackInfo ci) {
        Builds.reset();
    }

    @ModifyArg(method = "loadRenderers", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/BlockLeaves;setGraphicsLevel(Z)V"))
    private boolean ichor$leaves(boolean fancy) {
        return Settings.fancyLeaves(fancy);
    }

    @ModifyExpressionValue(method = "renderClouds", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/WorldProvider;getCloudHeight()F"))
    private float ichor$cloudHeight(float height) {
        return Settings.cloudHeight(height);
    }

    @WrapWithCondition(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;callList(I)V"))
    private boolean ichor$skyList(int list) {
        return Settings.drawSkyPart(list == glSkyList || list == glSkyList2);
    }

    @WrapWithCondition(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/vertex/VertexBuffer;drawArrays(I)V"))
    private boolean ichor$skyBuffer(VertexBuffer buffer, int mode) {
        return Settings.drawSkyPart(buffer == skyVBO || buffer == sky2VBO);
    }

    @ModifyExpressionValue(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/WorldProvider;calcSunriseSunsetColors(FF)[F"))
    private float[] ichor$sunrise(float[] colours) {
        return Settings.sunriseColours(colours);
    }

    /** The sun: the second Tessellator draw of renderSky; one not drawn is still finished. */
    @WrapOperation(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 1))
    private void ichor$sun(Tessellator tessellator, Operation<Void> draw) {
        if (Settings.sunMoon() && ShaderWorld.drawsSky("sun")) {
            draw.call(tessellator);
        } else {
            Draws.discard(tessellator);
        }
    }

    /** The moon: the third. */
    @WrapOperation(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 2))
    private void ichor$moon(Tessellator tessellator, Operation<Void> draw) {
        if (Settings.sunMoon() && ShaderWorld.drawsSky("moon")) {
            draw.call(tessellator);
        } else {
            Draws.discard(tessellator);
        }
    }

    /** The box below the horizon (the fourth draw), part of the sky. */
    @WrapOperation(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 3))
    private void ichor$voidBox(Tessellator tessellator, Operation<Void> draw) {
        if (Settings.drawSkyPart(true)) {
            draw.call(tessellator);
        } else {
            Draws.discard(tessellator);
        }
    }

    /** Resource packs' custom sky, drawn where the game turns to the sun's angle (before the sun, moon and stars). */
    @Inject(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getCelestialAngle(F)F", ordinal = 1))
    private void ichor$customSky(float partialTicks, int pass, CallbackInfo ci) {
        Sky.custom(theWorld, partialTicks);
        ShaderWorld.tiltSun();
    }

    @ModifyExpressionValue(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getStarBrightness(F)F"))
    private float ichor$stars(float brightness) {
        return Settings.starBrightness(brightness);
    }

    /** The block entities of the sections drawn (the first of the three loops; the others are beacons and damaged blocks). */
    @WrapWithCondition(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntity(Lnet/minecraft/tileentity/TileEntity;FI)V", ordinal = 0))
    private boolean ichor$blockEntity(TileEntityRendererDispatcher dispatcher, TileEntity entity, float partialTicks, int damage,
                                         @Local(argsOnly = true) ICamera camera) {
        return Entities.blockEntity(entity, camera);
    }

    /**
     * With Forge (vanilla has no such call, so none is required), the frustum test of a block entity's box. An infinite
     * one (Forge's INFINITE_EXTENT_AABB, a sign's among others) is always in view: the frustum's planes have exact zeros
     * when the camera looks straight ahead (as at spawn), and 0 * infinity is NaN, which fails the game's test.
     */
    @WrapOperation(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/ICamera;isBoundingBoxInFrustum(Lnet/minecraft/util/AxisAlignedBB;)Z"),
            require = 0)
    private boolean ichor$infiniteBox(ICamera camera, AxisAlignedBB box, Operation<Boolean> original) {
        return box.minX == Double.NEGATIVE_INFINITY || original.call(camera, box);
    }

    /** The block entities drawn wherever they are (beacons): only the kinds turned off are left out. */
    @WrapWithCondition(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntity(Lnet/minecraft/tileentity/TileEntity;FI)V", ordinal = 1))
    private boolean ichor$globalBlockEntity(TileEntityRendererDispatcher dispatcher, TileEntity entity, float partialTicks, int damage) {
        return Settings.drawBlockEntity(entity.getClass());
    }

    @ModifyExpressionValue(method = "setupTerrain", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;renderChunksMany:Z"))
    private boolean ichor$occlusionCulling(boolean cull) {
        return Settings.occlusionCulling(cull);
    }

    /**
     * {@code !chunksToUpdate.isEmpty()} in {@code setupTerrain}'s test of whether to walk the sections again: instead,
     * whether a build or the frustum changed ({@link Sections#walkNeeded}).
     */
    @Redirect(method = "setupTerrain", at = @At(value = "INVOKE", target = "Ljava/util/Set;isEmpty()Z", ordinal = 0))
    private boolean ichor$nothingToWalkFor(Set<?> chunksToUpdate, @Local(argsOnly = true) ICamera camera) {
        return !Sections.walkNeeded(camera);
    }

    /** The walk isn't marked dirty for a section drawn that waits for a build: its build will ({@link Sections#walkNeeded}). */
    @Redirect(method = "setupTerrain", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;displayListEntitiesDirty:Z",
            opcode = Opcodes.PUTFIELD, ordinal = 2))
    private void ichor$keepWalk(RenderGlobal self, boolean dirty) {
    }
}
