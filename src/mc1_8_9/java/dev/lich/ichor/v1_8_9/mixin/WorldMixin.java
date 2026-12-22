package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.DynamicLights;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Dynamic Lights ({@link DynamicLights}) in the light entities, particles and the held item are drawn with. */
@Mixin(World.class)
public abstract class WorldMixin {
    @Shadow
    @Final
    public boolean isRemote;

    @ModifyReturnValue(method = "getCombinedLight", at = @At("RETURN"))
    private int ichor$dynamicLights(int light, BlockPos pos, int minBlockLight) {
        return isRemote ? DynamicLights.light(light, pos.getX(), pos.getY(), pos.getZ()) : light;
    }
}
