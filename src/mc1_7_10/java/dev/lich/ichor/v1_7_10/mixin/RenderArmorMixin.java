package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.renderer.entity.RenderBiped;
import net.minecraft.entity.EntityLiving;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Custom armor textures ({@link Items}) of zombies, skeletons and the like: the game and Forge bind them the same way. */
@Mixin(RenderBiped.class)
public abstract class RenderArmorMixin {
    private static final String BIND = "Lnet/minecraft/client/renderer/entity/RenderBiped;bindTexture(Lnet/minecraft/util/ResourceLocation;)V";

    @WrapOperation(method = "shouldRenderPass(Lnet/minecraft/entity/EntityLiving;IF)I", at = @At(value = "INVOKE", target = BIND))
    private void ichor$armor(RenderBiped self, ResourceLocation texture, Operation<Void> original,
                                @Local(argsOnly = true) EntityLiving entity, @Local(argsOnly = true) int pass) {
        original.call(self, Items.armorTexture(entity, pass, false, texture));
    }

    @WrapOperation(method = "func_82408_c(Lnet/minecraft/entity/EntityLiving;IF)V", at = @At(value = "INVOKE", target = BIND))
    private void ichor$overlay(RenderBiped self, ResourceLocation texture, Operation<Void> original,
                                  @Local(argsOnly = true) EntityLiving entity, @Local(argsOnly = true) int pass) {
        original.call(self, Items.armorTexture(entity, pass, true, texture));
    }
}
