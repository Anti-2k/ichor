package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.v1_8_9.pack.PaneModels;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.io.InputStream;

/** The vanilla glass pane models and stained pane block states as OptiFine has them ({@link PaneModels}). */
@Mixin(DefaultResourcePack.class)
public abstract class DefaultResourcePackMixin {
    @ModifyReturnValue(method = "getInputStream", at = @At("RETURN"))
    private InputStream ichor$paneModels(InputStream in, ResourceLocation location) {
        return PaneModels.stream(location, in);
    }
}
