package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Custom armor textures ({@link Items}) of players. */
@Mixin(RenderPlayer.class)
public abstract class RenderPlayerArmorMixin {
    private static final String BIND = "Lnet/minecraft/client/renderer/entity/RenderPlayer;bindTexture(Lnet/minecraft/util/ResourceLocation;)V";

    @WrapOperation(method = "shouldRenderPass(Lnet/minecraft/client/entity/AbstractClientPlayer;IF)I", at = @At(value = "INVOKE", target = BIND))
    private void ichor$armor(RenderPlayer self, ResourceLocation texture, Operation<Void> original,
                                @Local(argsOnly = true) AbstractClientPlayer player, @Local(argsOnly = true) int pass) {
        original.call(self, Items.armorTexture(player, pass, false, texture));
    }

    @WrapOperation(method = "func_82408_c(Lnet/minecraft/client/entity/AbstractClientPlayer;IF)V", at = @At(value = "INVOKE", target = BIND))
    private void ichor$overlay(RenderPlayer self, ResourceLocation texture, Operation<Void> original,
                                  @Local(argsOnly = true) AbstractClientPlayer player, @Local(argsOnly = true) int pass) {
        original.call(self, Items.armorTexture(player, pass, true, texture));
    }
}
