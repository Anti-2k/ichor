package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.Swamp;
import net.minecraft.util.BlockPos;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.BiomeGenSwamp;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Swamp Colors off: swamps' grass and leaves as any biome's of their climate ({@link Swamp}). */
@Mixin(BiomeGenSwamp.class)
public abstract class BiomeGenSwampMixin {
    @Inject(method = "getGrassColorAtPos", at = @At("HEAD"), cancellable = true)
    private void ichor$grass(BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if (!Swamp.colors()) {
            cir.setReturnValue(Swamp.grass((BiomeGenBase) (Object) this, pos));
        }
    }

    @Inject(method = "getFoliageColorAtPos", at = @At("HEAD"), cancellable = true)
    private void ichor$foliage(BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if (!Swamp.colors()) {
            cir.setReturnValue(Swamp.foliage((BiomeGenBase) (Object) this, pos));
        }
    }
}
