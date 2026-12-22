package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderXPOrb;
import net.minecraft.entity.item.EntityXPOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' XP orb colours ({@code xporb.png}, {@code xporb.time}). */
@Mixin(RenderXPOrb.class)
public abstract class RenderXPOrbMixin {
    @WrapOperation(method = "doRender(Lnet/minecraft/entity/item/EntityXPOrb;DDDFF)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/WorldRenderer;color(IIII)Lnet/minecraft/client/renderer/WorldRenderer;"))
    private WorldRenderer ichor$orbColor(WorldRenderer buffer, int r, int g, int b, int a, Operation<WorldRenderer> original,
                                           @Local(argsOnly = true) EntityXPOrb orb, @Local(argsOnly = true, ordinal = 1) float partialTicks) {
        return Colors.xpOrb(buffer, r, g, b, a, orb, partialTicks);
    }
}
