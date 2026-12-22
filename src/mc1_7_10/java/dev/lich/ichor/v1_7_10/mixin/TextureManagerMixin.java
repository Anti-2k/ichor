package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.pack.Animations;
import dev.lich.ichor.v1_7_10.pack.Binds;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Resource packs' custom animations advance after the game's animated textures ({@link Animations}); the textures the
 * game binds are swapped as the packs' OptiFine formats say ({@link Binds}).
 */
@Mixin(TextureManager.class)
public abstract class TextureManagerMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void ichor$customAnimations(CallbackInfo ci) {
        Animations.tick();
    }

    @ModifyVariable(method = "bindTexture", at = @At("HEAD"), argsOnly = true)
    private ResourceLocation ichor$swap(ResourceLocation location) {
        return Binds.bind(location);
    }
}
