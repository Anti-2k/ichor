package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.patch.Settings;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.layers.LayerCape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Capes setting: no cape layer while capes aren't shown. */
@Mixin(LayerCape.class)
public abstract class LayerCapeMixin {
    @Inject(method = "doRenderLayer(Lnet/minecraft/client/entity/AbstractClientPlayer;FFFFFFF)V", at = @At("HEAD"), cancellable = true)
    private void ichor$cape(AbstractClientPlayer player, float limbSwing, float limbAmount, float partialTicks, float age, float yaw,
                               float pitch, float scale, CallbackInfo ci) {
        if (!Settings.capes()) {
            ci.cancel();
        }
    }
}
