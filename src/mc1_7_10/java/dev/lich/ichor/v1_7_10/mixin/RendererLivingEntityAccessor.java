package dev.lich.ichor.v1_7_10.mixin;

import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A living entity's name tag ({@code passSpecialRender}, protected), drawn alone for an entity Entity Culling hides. */
@Mixin(RendererLivingEntity.class)
public interface RendererLivingEntityAccessor {
    @Invoker("passSpecialRender")
    void ichor$passSpecialRender(EntityLivingBase entity, double x, double y, double z);
}
