package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.BakedChests;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityEnderChest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fast Chests: a chest opened or closed is built into its section again ({@link BakedChests}). */
@Mixin(TileEntityEnderChest.class)
public abstract class TileEntityEnderChestMixin {
    @Inject(method = "receiveClientEvent", at = @At("RETURN"))
    private void ichor$event(int id, int type, CallbackInfoReturnable<Boolean> cir) {
        BakedChests.event((TileEntity) (Object) this, id);
    }
}
