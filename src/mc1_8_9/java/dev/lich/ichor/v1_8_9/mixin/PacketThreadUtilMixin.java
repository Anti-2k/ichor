package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.LeftWorld;
import net.minecraft.network.INetHandler;
import net.minecraft.network.PacketThreadUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Packets queued for the game's own thread ({@link LeftWorld}). */
@Mixin(PacketThreadUtil.class)
public abstract class PacketThreadUtilMixin {
    @ModifyArg(method = "checkThreadAndEnqueue", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/IThreadListener;addScheduledTask(Ljava/lang/Runnable;)Lcom/google/common/util/concurrent/ListenableFuture;"))
    private static Runnable ichor$unlessLeft(Runnable task, @Local(argsOnly = true) INetHandler handler) {
        return LeftWorld.unlessLeft(task, handler);
    }
}
