package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The Clouds setting, which takes the game's own Clouds option's place, and Render Distance up to 32 chunks. */
@Mixin(GameSettings.class)
public abstract class GameSettingsMixin {
    @ModifyReturnValue(method = "shouldRenderClouds", at = @At("RETURN"))
    private boolean ichor$clouds(boolean game) {
        return Settings.cloudsOn(game);
    }

    /** Render Distance up to 32 chunks ({@link Settings#renderDistanceMax}). */
    @ModifyArg(method = "<init>(Lnet/minecraft/client/Minecraft;Ljava/io/File;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/settings/GameSettings$Options;setValueMax(F)V"))
    private float ichor$renderDistanceMax(float game) {
        return Settings.renderDistanceMax(game);
    }
}
