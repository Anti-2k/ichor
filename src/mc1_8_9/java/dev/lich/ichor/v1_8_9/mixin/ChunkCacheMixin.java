package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.DynamicLights;
import dev.lich.ichor.v1_8_9.chunk.Region;
import net.minecraft.util.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Dynamic Lights ({@link DynamicLights}) in the light chunk sections are built with (the cache of a client world), and
 * a section's biomes from its copy ({@code chunk.SectionCopy}).
 */
@Mixin(ChunkCache.class)
public abstract class ChunkCacheMixin {
    @Shadow
    protected World worldObj;

    @ModifyReturnValue(method = "getCombinedLight", at = @At("RETURN"))
    private int ichor$dynamicLights(int light, BlockPos pos, int minBlockLight) {
        return worldObj.isRemote ? DynamicLights.light(light, pos.getX(), pos.getY(), pos.getZ()) : light;
    }

    @Redirect(method = "getBiomeGenForCoords", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;getBiomeGenForCoords(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/world/biome/BiomeGenBase;"))
    private BiomeGenBase ichor$biome(World world, BlockPos pos) {
        return this instanceof Region region ? region.ichor$copy().biome(pos) : world.getBiomeGenForCoords(pos);
    }
}
