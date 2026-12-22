package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.DynamicLights;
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

    @ModifyReturnValue(method = "getLightBrightnessForSkyBlocks", at = @At("RETURN"))
    private int ichor$dynamicLights(int light, int x, int y, int z, int minBlockLight) {
        return isRemote ? DynamicLights.light(light, x, y, z) : light;
    }
}
