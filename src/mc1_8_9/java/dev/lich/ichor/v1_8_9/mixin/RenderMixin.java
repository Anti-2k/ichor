package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.pack.Cem;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The Entity Shadows setting, where the game decides whether to draw an entity's shadow; and a custom entity model's
 * texture ({@link Cem}), where the renderer binds the entity's. Name Tag Distance.
 */
@Mixin(Render.class)
public abstract class RenderMixin {
    @ModifyExpressionValue(method = "doRenderShadowAndFire", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;entityShadows:Z"))
    private boolean ichor$shadows(boolean game) {
        return Settings.entityShadows(game);
    }

    /** A name tag's range test: the Name Tag Distance setting. */
    @ModifyExpressionValue(method = "renderLivingLabel", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getDistanceSqToEntity(Lnet/minecraft/entity/Entity;)D"))
    private double ichor$nameTagRange(double distanceSq) {
        return Settings.nameTagDistanceSq(distanceSq);
    }

    @ModifyExpressionValue(method = "bindEntityTexture", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/Render;getEntityTexture(Lnet/minecraft/entity/Entity;)Lnet/minecraft/util/ResourceLocation;"))
    private ResourceLocation ichor$texture(ResourceLocation original) {
        return Cem.texture((Render<?>) (Object) this, original);
    }
}
