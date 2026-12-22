package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.patch.Settings;
import net.minecraft.block.BlockGrass;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockLiquid;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Smooth Biomes off: grass, leaves and water average their colour over the 3x3 columns around them; each of the nine
 * samples asks for the block's own biome instead, so the average is that biome's colour.
 */
@Mixin({BlockGrass.class, BlockLeaves.class, BlockLiquid.class})
public abstract class BiomeColorMixin {
    @WrapOperation(method = "colorMultiplier", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/IBlockAccess;getBiomeGenForCoords(II)Lnet/minecraft/world/biome/BiomeGenBase;"))
    private BiomeGenBase ichor$smoothBiomes(IBlockAccess world, int x, int z, Operation<BiomeGenBase> original,
                                               @Local(argsOnly = true, ordinal = 0) int blockX,
                                               @Local(argsOnly = true, ordinal = 2) int blockZ) {
        return Settings.smoothBiomes() ? original.call(world, x, z) : original.call(world, blockX, blockZ);
    }
}
