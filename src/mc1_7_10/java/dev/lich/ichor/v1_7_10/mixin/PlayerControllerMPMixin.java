package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.pack.Guis;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The block and entity the player last clicked, for custom GUIs ({@link Guis}); nothing the controller does changes. */
@Mixin(PlayerControllerMP.class)
public abstract class PlayerControllerMPMixin {
    @Inject(method = "clickBlock", at = @At("HEAD"))
    private void ichor$click(int x, int y, int z, int side, CallbackInfo ci) {
        Guis.clickedBlock(x, y, z);
    }

    @Inject(method = "onPlayerDamageBlock", at = @At("HEAD"))
    private void ichor$damage(int x, int y, int z, int side, CallbackInfo ci) {
        Guis.clickedBlock(x, y, z);
    }

    @Inject(method = "onPlayerRightClick", at = @At("HEAD"))
    private void ichor$use(EntityPlayer player, World world, ItemStack stack, int x, int y, int z, int side, Vec3 hit,
                              CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedBlock(x, y, z);
    }

    @Inject(method = "interactWithEntitySendPacket", at = @At("HEAD"))
    private void ichor$interact(EntityPlayer player, Entity target, CallbackInfoReturnable<Boolean> cir) {
        Guis.clickedEntity(target);
    }
}
