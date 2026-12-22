package dev.lich.ichor.v1_8_9.mixin;

import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** An entity's name tag ({@code renderName}, protected), drawn alone for an entity Entity Culling hides. */
@Mixin(Render.class)
public interface RenderAccessor {
    @Invoker("renderName")
    void ichor$renderName(Entity entity, double x, double y, double z);
}
