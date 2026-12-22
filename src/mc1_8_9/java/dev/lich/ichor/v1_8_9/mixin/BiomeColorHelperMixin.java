package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.chunk.SectionCopy;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeColorHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * In a chunk section's build, grass, leaves and water take their colour from the section's copy, which works each
 * block's out once ({@link SectionCopy#color}). Smooth Biomes off: they take their own biome's colour instead of the
 * average over the 3x3 columns around them.
 */
@Mixin(BiomeColorHelper.class)
public abstract class BiomeColorHelperMixin {
    @Inject(method = "getGrassColorAtPos", at = @At("HEAD"), cancellable = true)
    private static void ichor$grass(IBlockAccess world, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        SectionCopy copy = SectionCopy.of(world);
        if (copy != null) {
            cir.setReturnValue(copy.color(pos, SectionCopy.GRASS));
        } else if (!Settings.smoothBiomes()) {
            cir.setReturnValue(world.getBiomeGenForCoords(pos).getGrassColorAtPos(pos));
        }
    }

    @Inject(method = "getFoliageColorAtPos", at = @At("HEAD"), cancellable = true)
    private static void ichor$foliage(IBlockAccess world, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        SectionCopy copy = SectionCopy.of(world);
        if (copy != null) {
            cir.setReturnValue(copy.color(pos, SectionCopy.FOLIAGE));
        } else if (!Settings.smoothBiomes()) {
            cir.setReturnValue(world.getBiomeGenForCoords(pos).getFoliageColorAtPos(pos));
        }
    }

    @Inject(method = "getWaterColorAtPos", at = @At("HEAD"), cancellable = true)
    private static void ichor$water(IBlockAccess world, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        SectionCopy copy = SectionCopy.of(world);
        if (copy != null) {
            cir.setReturnValue(copy.color(pos, SectionCopy.WATER));
        } else if (!Settings.smoothBiomes()) {
            cir.setReturnValue(world.getBiomeGenForCoords(pos).waterColorMultiplier);
        }
    }
}
