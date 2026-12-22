package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.chunk.Region;
import dev.lich.ichor.v1_8_9.chunk.SectionCopy;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.RegionRenderCache;
import net.minecraft.util.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A chunk section's region gets the mod's copy of it ({@link SectionCopy}), which fills its block state array. */
@Mixin(RegionRenderCache.class)
public abstract class RegionRenderCacheMixin implements Region {
    @Shadow
    @Final
    private BlockPos position;
    @Shadow
    private IBlockState[] blockStates;
    @Unique
    private SectionCopy ichor$copy;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void ichor$copy(World world, BlockPos from, BlockPos to, int subtract, CallbackInfo ci) {
        ichor$copy = new SectionCopy((ChunkCache) (Object) this, position, blockStates);
    }

    @Override
    public SectionCopy ichor$copy() {
        return ichor$copy;
    }
}
