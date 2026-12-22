package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.patch.MapAtlas;
import net.minecraft.client.gui.MapItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast Item Frames: the shared texture ({@link MapAtlas}) emptied with the game's own map textures. */
@Mixin(MapItemRenderer.class)
public abstract class MapItemRendererMixin {
    @Inject(method = "clearLoadedMaps", at = @At("HEAD"))
    private void ichor$cleared(CallbackInfo ci) {
        MapAtlas.clear();
    }
}
