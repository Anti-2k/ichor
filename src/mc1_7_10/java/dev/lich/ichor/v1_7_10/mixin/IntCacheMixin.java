package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.IntCaches;
import net.minecraft.world.gen.layer.IntCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The biome layers' arrays, kept for each thread instead of shared by all ({@link IntCaches}). */
@Mixin(IntCache.class)
public abstract class IntCacheMixin {
    @Inject(method = "getIntCache", at = @At("HEAD"), cancellable = true)
    private static void ichor$get(int size, CallbackInfoReturnable<int[]> cir) {
        cir.setReturnValue(IntCaches.get(size));
    }

    @Inject(method = "resetIntCache", at = @At("HEAD"), cancellable = true)
    private static void ichor$reset(CallbackInfo ci) {
        IntCaches.reset();
        ci.cancel();
    }

    @Inject(method = "getCacheSizes", at = @At("HEAD"), cancellable = true)
    private static void ichor$sizes(CallbackInfoReturnable<String> cir) {
        cir.setReturnValue(IntCaches.sizes());
    }
}
