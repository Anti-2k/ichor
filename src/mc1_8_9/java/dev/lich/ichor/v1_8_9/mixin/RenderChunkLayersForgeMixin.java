package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Layers;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.EnumWorldBlockLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Resource packs' block layers ({@link Layers}) with Forge, whose chunk builder asks each block whether it draws in each
 * layer ({@code Block.canRenderInLayer}, Forge's own method, so not in the game's classes this is compiled against).
 */
@Mixin(RenderChunk.class)
public abstract class RenderChunkLayersForgeMixin {
    @WrapOperation(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/Block;canRenderInLayer(Lnet/minecraft/util/EnumWorldBlockLayer;)Z", remap = false))
    private boolean ichor$layer(Block block, EnumWorldBlockLayer layer, Operation<Boolean> original) {
        return Layers.canRender(block, layer, original.call(block, layer));
    }
}
