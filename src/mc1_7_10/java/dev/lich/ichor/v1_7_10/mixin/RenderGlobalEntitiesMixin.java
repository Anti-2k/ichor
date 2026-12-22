package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.Entities;
import dev.lich.ichor.v1_7_10.ItemFrames;
import dev.lich.ichor.v1_7_10.ShaderPacks;
import net.minecraft.entity.EntityLivingBase;
import dev.lich.ichor.v1_7_10.pack.RandomMobs;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Entities and block entities drawn only where the camera can see into and a line of sight reaches ({@link Entities}),
 * and not the kinds turned off. Random entity textures
 * ({@link RandomMobs}) know which entity is drawn, and where each spawned.
 */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalEntitiesMixin {
    @Shadow
    private WorldClient theWorld;

    @WrapOperation(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/RenderManager;renderEntitySimple(Lnet/minecraft/entity/Entity;F)Z"))
    private boolean ichor$drawing(RenderManager manager, Entity entity, float partialTicks, Operation<Boolean> original) {
        if (!Settings.drawEntity(entity.getClass())) {
            return false;
        }
        RandomMobs.begin(entity);
        Entities.begin(entity);
        ShaderPacks.drawing(entity);
        try {
            return original.call(manager, entity, partialTicks);
        } finally {
            ShaderPacks.drawn();
            Entities.end();
            RandomMobs.end();
        }
    }

    @Inject(method = "renderEntities", at = @At("HEAD"))
    private void ichor$entitiesStarted(EntityLivingBase view, ICamera camera, float partialTicks, CallbackInfo ci) {
        Entities.frame(theWorld, view, partialTicks);
    }

    /** All entities are drawn: the maps in item frames, kept to be drawn together ({@link ItemFrames}). */
    @Inject(method = "renderEntities", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", args = "ldc=blockentities"))
    private void ichor$maps(CallbackInfo ci) {
        ItemFrames.drawMaps();
    }

    @Inject(method = "onEntityCreate", at = @At("HEAD"))
    private void ichor$spawned(Entity entity, CallbackInfo ci) {
        RandomMobs.spawned(entity, theWorld);
    }

    /** Every frustum test of renderEntities: an entity's, a leash holder's, and with Forge a block entity's. */
    @WrapOperation(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/ICamera;isBoundingBoxInFrustum(Lnet/minecraft/util/AxisAlignedBB;)Z"))
    private boolean ichor$inView(ICamera camera, AxisAlignedBB box, Operation<Boolean> original) {
        return Entities.inView(original.call(camera, box), box);
    }

    @WrapWithCondition(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntity(Lnet/minecraft/tileentity/TileEntity;F)V"))
    private boolean ichor$blockEntity(TileEntityRendererDispatcher dispatcher, TileEntity entity, float partialTicks,
                                         @Local(argsOnly = true) ICamera camera) {
        return Entities.blockEntity(entity, camera);
    }
}
