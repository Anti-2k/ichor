package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.pack.Guis;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The block and entity the player last clicked, for custom GUIs ({@link Guis}); nothing the controller does changes. */
@Mixin(PlayerControllerMP.class)
public abstract class PlayerControllerMPMixin {
    @Inject(method = "clickBlock", at = @At("HEAD"))
    private void ichor$click(BlockPos pos, EnumFacing face, CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedBlock(pos);
    }

    @Inject(method = "onPlayerDamageBlock", at = @At("HEAD"))
    private void ichor$damage(BlockPos pos, EnumFacing face, CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedBlock(pos);
    }

    @Inject(method = "onPlayerRightClick", at = @At("HEAD"))
    private void ichor$use(EntityPlayerSP player, WorldClient world, ItemStack stack, BlockPos pos, EnumFacing face, Vec3 hit,
                              CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedBlock(pos);
    }

    @Inject(method = "interactWithEntitySendPacket", at = @At("HEAD"))
    private void ichor$interact(EntityPlayer player, Entity target, CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedEntity(target);
    }

    @Inject(method = "isPlayerRightClickingOnEntity", at = @At("HEAD"))
    private void ichor$interactAt(EntityPlayer player, Entity target, MovingObjectPosition hit, CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedEntity(target);
    }
}
