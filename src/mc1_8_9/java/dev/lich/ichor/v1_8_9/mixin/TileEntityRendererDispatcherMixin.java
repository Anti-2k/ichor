package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.pack.RandomMobs;
import dev.lich.ichor.v1_8_9.BakedChests;
import dev.lich.ichor.v1_8_9.ShaderPacks;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The Entity Distance setting for block entities: their range, scaled. The block entity drawn, for {@link RandomMobs};
 * drawn twice where it has emissive textures ({@link Emissive}). Chests it draws, for {@link BakedChests}.
 * Shader packs are told its id ({@link ShaderPacks}).
 */
@Mixin(TileEntityRendererDispatcher.class)
public abstract class TileEntityRendererDispatcherMixin {
    @ModifyExpressionValue(method = "renderTileEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/tileentity/TileEntity;getMaxRenderDistanceSquared()D"))
    private double ichor$range(double rangeSq) {
        return Settings.blockEntityRangeSq(rangeSq);
    }

    @WrapOperation(method = "renderTileEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntityAt(Lnet/minecraft/tileentity/TileEntity;DDDFI)V"))
    private void ichor$emissive(TileEntityRendererDispatcher dispatcher, TileEntity entity, double x, double y, double z, float partialTicks,
                                   int destroyStage, Operation<Void> original) {
        Emissive.twice(() -> original.call(dispatcher, entity, x, y, z, partialTicks, destroyStage));
    }

    @Inject(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntity;DDDFI)V", at = @At("HEAD"))
    private void ichor$drawing(TileEntity entity, double x, double y, double z, float partialTicks, int destroyStage, CallbackInfo ci) {
        BakedChests.drawn(entity, destroyStage);
        RandomMobs.beginTile(entity);
        ShaderPacks.drawing(entity);
    }

    @Inject(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntity;DDDFI)V", at = @At("RETURN"))
    private void ichor$drawn(TileEntity entity, double x, double y, double z, float partialTicks, int destroyStage, CallbackInfo ci) {
        RandomMobs.endTile();
        ShaderPacks.drawn();
    }
}
