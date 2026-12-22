package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.SkyBlend;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The sky's colour with Forge, whose method this is, blended over the biomes around once a position ({@link SkyBlend}). */
@Mixin(World.class)
public abstract class WorldSkyForgeMixin {
    @WrapOperation(method = "getSkyColorBody", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraftforge/client/ForgeHooksClient;getSkyBlendColour(Lnet/minecraft/world/World;Lnet/minecraft/util/BlockPos;)I"))
    private int ichor$blendOnce(World world, BlockPos at, Operation<Integer> original) {
        return SkyBlend.colour(world, at, original);
    }
}
