package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The Clouds setting, which takes the game's own Clouds option's place; its Default follows Graphics. Render Distance up
 * to 32 chunks whatever the heap.
 */
@Mixin(GameSettings.class)
public abstract class GameSettingsMixin {
    @Shadow
    public boolean fancyGraphics;

    @ModifyReturnValue(method = "shouldRenderClouds", at = @At("RETURN"))
    private int ichor$clouds(int game) {
        return Settings.clouds(game, fancyGraphics);
    }

    /** Render Distance up to 32 chunks ({@link Settings#renderDistanceMax}). */
    @ModifyArg(method = "<init>(Lnet/minecraft/client/Minecraft;Ljava/io/File;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/settings/GameSettings$Options;setValueMax(F)V"))
    private float ichor$renderDistanceMax(float game) {
        return Settings.renderDistanceMax(game);
    }
}
