package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.DynamicLights;
import dev.lich.ichor.v1_7_10.chunk.ChunkBuilder;
import dev.lich.ichor.v1_7_10.chunk.Tessellators;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Biomes on a chunk builder thread come from the cache's chunks only ({@link ChunkBuilder#biome}); Dynamic Lights
 * ({@link DynamicLights}) in the light chunk sections are built with.
 */
@Mixin(ChunkCache.class)
public abstract class ChunkCacheMixin {
    @Shadow
    private int chunkX;
    @Shadow
    private int chunkZ;
    @Shadow
    private Chunk[][] chunkArray;
    @Shadow
    private World worldObj;

    @Inject(method = "getBiomeGenForCoords", at = @At("HEAD"), cancellable = true)
    private void ichor$biome(int x, int z, CallbackInfoReturnable<BiomeGenBase> cir) {
        if (Tessellators.onWorker()) {
            cir.setReturnValue(ChunkBuilder.biome(chunkArray, chunkX, chunkZ, x, z));
        }
    }

    @ModifyReturnValue(method = "getLightBrightnessForSkyBlocks", at = @At("RETURN"))
    private int ichor$dynamicLights(int light, int x, int y, int z, int minBlockLight) {
        return worldObj.isRemote ? DynamicLights.light(light, x, y, z) : light;
    }
}
