package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.Swamp;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.BiomeGenSwamp;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Swamp Colors off: swamps' grass and leaves as any biome's of their climate ({@link Swamp}). */
@Mixin(BiomeGenSwamp.class)
public abstract class BiomeGenSwampMixin {
    @Inject(method = "getBiomeGrassColor", at = @At("HEAD"), cancellable = true)
    private void ichor$grass(int x, int y, int z, CallbackInfoReturnable<Integer> cir) {
        if (!Swamp.colors()) {
            cir.setReturnValue(Swamp.grass((BiomeGenBase) (Object) this, x, y, z));
        }
    }

    @Inject(method = "getBiomeFoliageColor", at = @At("HEAD"), cancellable = true)
    private void ichor$foliage(int x, int y, int z, CallbackInfoReturnable<Integer> cir) {
        if (!Swamp.colors()) {
            cir.setReturnValue(Swamp.foliage((BiomeGenBase) (Object) this, x, y, z));
        }
    }
}
