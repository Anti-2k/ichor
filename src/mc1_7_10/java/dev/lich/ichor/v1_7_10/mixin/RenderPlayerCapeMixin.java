package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The Capes setting: a player's cape is drawn only if it has one (as the game asks) and capes are shown. */
@Mixin(RenderPlayer.class)
public abstract class RenderPlayerCapeMixin {
    @ModifyExpressionValue(method = "renderEquippedItems(Lnet/minecraft/client/entity/AbstractClientPlayer;F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/entity/AbstractClientPlayer;func_152122_n()Z"))
    private boolean ichor$cape(boolean hasCape) {
        return hasCape && Settings.capes();
    }
}
