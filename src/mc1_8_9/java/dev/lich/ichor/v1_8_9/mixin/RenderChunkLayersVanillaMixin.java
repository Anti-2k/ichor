package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Layers;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.EnumWorldBlockLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' block layers ({@link Layers}) without Forge: the layer the game's chunk builder puts a block in. */
@Mixin(RenderChunk.class)
public abstract class RenderChunkLayersVanillaMixin {
    @WrapOperation(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/Block;getBlockLayer()Lnet/minecraft/util/EnumWorldBlockLayer;"))
    private EnumWorldBlockLayer ichor$layer(Block block, Operation<EnumWorldBlockLayer> original) {
        return Layers.layer(block, original.call(block));
    }
}
