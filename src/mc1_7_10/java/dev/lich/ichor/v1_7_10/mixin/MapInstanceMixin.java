package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.MapAtlas;
import net.minecraft.client.gui.MapItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast Item Frames: a map's place in the shared texture ({@link MapAtlas}), and when its colours changed. */
@Mixin(MapItemRenderer.Instance.class)
public abstract class MapInstanceMixin implements MapAtlas.Holder {
    @Unique
    private final MapAtlas.Entry ichor$map = new MapAtlas.Entry();

    @Override
    public MapAtlas.Entry ichor$map() {
        return ichor$map;
    }

    @Inject(method = "func_148236_a", at = @At("TAIL"))
    private void ichor$changed(CallbackInfo ci) {
        ichor$map.changed();
    }
}
