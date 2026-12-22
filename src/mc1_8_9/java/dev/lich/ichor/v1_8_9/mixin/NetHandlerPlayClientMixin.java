package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.LeftWorld;
import net.minecraft.client.network.NetHandlerPlayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The connection lets go of its world as the player leaves it ({@link LeftWorld}). */
@Mixin(NetHandlerPlayClient.class)
public abstract class NetHandlerPlayClientMixin {
    @Inject(method = "cleanup", at = @At("HEAD"))
    private void ichor$left(CallbackInfo ci) {
        LeftWorld.left((NetHandlerPlayClient) (Object) this);
    }
}
