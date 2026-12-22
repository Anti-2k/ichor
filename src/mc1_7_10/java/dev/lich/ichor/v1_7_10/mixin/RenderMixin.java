package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.renderer.entity.Render;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The Entity Shadows setting, where the game decides whether to draw an entity's shadow; Name Tag Distance. */
@Mixin(Render.class)
public abstract class RenderMixin {
    @ModifyExpressionValue(method = "doRenderShadowAndFire", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;fancyGraphics:Z"))
    private boolean ichor$shadows(boolean game) {
        return Settings.entityShadows(game);
    }

    /** A name tag's range test (renderLivingLabel): the Name Tag Distance setting. */
    @ModifyExpressionValue(method = "func_147906_a", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getDistanceSqToEntity(Lnet/minecraft/entity/Entity;)D"))
    private double ichor$nameTagRange(double distanceSq) {
        return Settings.nameTagDistanceSq(distanceSq);
    }
}
