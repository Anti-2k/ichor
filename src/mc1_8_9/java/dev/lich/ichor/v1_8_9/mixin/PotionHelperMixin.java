package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Resource packs' potion colours ({@code potion.<name>}, {@code potion.water}), for bottles and effect particles. */
@Mixin(PotionHelper.class)
public abstract class PotionHelperMixin {
    @WrapOperation(method = "calcPotionLiquidColor", at = @At(value = "INVOKE", target = "Lnet/minecraft/potion/Potion;getLiquidColor()I"))
    private static int ichor$potionColor(Potion potion, Operation<Integer> original) {
        return Colors.potion(potion, original.call(potion));
    }

    @ModifyConstant(method = "calcPotionLiquidColor", constant = @Constant(intValue = 3694022))
    private static int ichor$waterColor(int color) {
        return Colors.waterBottle(color);
    }
}
