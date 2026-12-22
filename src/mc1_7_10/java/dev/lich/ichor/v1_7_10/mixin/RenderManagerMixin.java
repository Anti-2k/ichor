package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.v1_7_10.Entities;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Entity Culling: an entity {@code RenderGlobal.renderEntities} draws that no line of sight reaches gets only its name
 * tag in place of its renderer, and no shadow or fire ({@link Entities#hidden}); nor has one in a shader pack's shadow map.
 */
@Mixin(RenderManager.class)
public abstract class RenderManagerMixin {
    @WrapOperation(method = "func_147939_a", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/Render;doRender(Lnet/minecraft/entity/Entity;DDDFF)V"))
    private void ichor$draw(Render render, Entity entity, double x, double y, double z, float yaw, float partialTicks,
                               Operation<Void> original) {
        if (Entities.hidden(entity)) {
            Entities.drawHidden(render, entity, x, y, z);
        } else {
            original.call(render, entity, x, y, z, yaw, partialTicks);
        }
    }

    @WrapWithCondition(method = "func_147939_a", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/Render;doRenderShadowAndFire(Lnet/minecraft/entity/Entity;DDDFF)V"))
    private boolean ichor$shadow(Render render, Entity entity, double x, double y, double z, float yaw, float partialTicks) {
        return !Entities.hidden(entity) && !ShaderWorld.shadows();
    }
}
