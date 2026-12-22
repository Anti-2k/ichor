package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.SmartLeaves;
import net.minecraft.block.BlockLeavesBase;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Leaves: Smart ({@link SmartLeaves}). */
@Mixin(BlockLeavesBase.class)
public abstract class BlockLeavesBaseMixin {
    @Inject(method = "shouldSideBeRendered", at = @At("HEAD"), cancellable = true)
    private void ichor$smartLeaves(IBlockAccess world, BlockPos pos, EnumFacing side, CallbackInfoReturnable<Boolean> cir) {
        if (SmartLeaves.hidden(world, pos, side)) {
            cir.setReturnValue(false);
        }
    }
}
