package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.Entities;
import dev.lich.ichor.v1_8_9.ItemFrames;
import dev.lich.ichor.v1_8_9.ShaderPacks;
import dev.lich.ichor.v1_8_9.pack.RandomMobs;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Random entity textures ({@link RandomMobs}) know which entity is drawn, and where each spawned. The kinds of entities
 * turned off aren't drawn, nor those no line of sight reaches ({@link Entities#begin}); the frame's camera for entity
 * culling ({@link Entities#frame}).
 */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalEntitiesMixin {
    @Shadow
    private WorldClient theWorld;

    @WrapOperation(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/RenderManager;renderEntitySimple(Lnet/minecraft/entity/Entity;F)Z"))
    private boolean ichor$drawing(RenderManager manager, Entity entity, float partialTicks, Operation<Boolean> original) {
        if (!Settings.drawEntity(entity.getClass())) {
            return false;
        }
        RandomMobs.begin(entity);
        Entities.begin(entity);
        ShaderPacks.drawing(entity);
        try {
            return original.call(manager, entity, partialTicks);
        } finally {
            ShaderPacks.drawn();
            Entities.end();
            RandomMobs.end();
        }
    }

    @Inject(method = "renderEntities", at = @At("HEAD"))
    private void ichor$entitiesStarted(Entity view, ICamera camera, float partialTicks, CallbackInfo ci) {
        Entities.frame(theWorld, view, partialTicks);
    }

    /** All entities are drawn: the maps in item frames, kept to be drawn together ({@link ItemFrames}). */
    @Inject(method = "renderEntities", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", args = "ldc=blockentities"))
    private void ichor$maps(CallbackInfo ci) {
        ItemFrames.drawMaps();
    }

    @Inject(method = "onEntityAdded", at = @At("HEAD"))
    private void ichor$spawned(Entity entity, CallbackInfo ci) {
        RandomMobs.spawned(entity, theWorld);
    }
}
