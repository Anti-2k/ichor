package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.lich.ichor.v1_7_10.BakedChests;
import dev.lich.ichor.v1_7_10.ShaderPacks;
import net.minecraft.tileentity.TileEntity;

/**
 * The Entity Distance setting for block entities: their range, scaled. Chests it draws, for {@link BakedChests}. Shader
 * packs are told its id ({@link ShaderPacks}).
 */
@Mixin(TileEntityRendererDispatcher.class)
public abstract class TileEntityRendererDispatcherMixin {
    @ModifyExpressionValue(method = "renderTileEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/tileentity/TileEntity;getMaxRenderDistanceSquared()D"))
    private double ichor$range(double rangeSq) {
        return Settings.blockEntityRangeSq(rangeSq);
    }

    @Inject(method = "renderTileEntityAt", at = @At("HEAD"))
    private void ichor$drawn(TileEntity entity, double x, double y, double z, float partialTicks, CallbackInfo ci) {
        BakedChests.drawn(entity);
        ShaderPacks.drawing(entity);
    }

    @Inject(method = "renderTileEntityAt", at = @At("RETURN"))
    private void ichor$done(TileEntity entity, double x, double y, double z, float partialTicks, CallbackInfo ci) {
        ShaderPacks.drawn();
    }
}
