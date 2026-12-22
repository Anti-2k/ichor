package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiIngame;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.Hud;
import dev.lich.ichor.v1_8_9.Zoom;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.Vec3;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import dev.lich.ichor.v1_8_9.pack.Layers;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Fog, Fog Start, Rain & Snow and Dynamic FOV settings, the zoom, HUD Frame Rate, FPS Counter, and resource packs' fog and lightmap
 * colours ({@link Colors}), and the alpha test of the cutout layers where a pack moves blocks into them ({@link Layers}).
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Shadow
    private Minecraft mc;
    @Shadow
    private float torchFlickerX;
    @Shadow
    private boolean lightmapUpdateNeeded;
    @Shadow
    @Final
    private int[] lightmapColors;
    @Shadow
    @Final
    private DynamicTexture lightmapTexture;
    @Shadow
    private float fogColorRed;
    @Shadow
    private float fogColorGreen;
    @Shadow
    private float fogColorBlue;
    @Shadow
    private boolean cloudFog;
    @Shadow
    private float farPlaneDistance;

    @ModifyArg(method = "renderWorld", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;alphaFunc(IF)V"), index = 1)
    private float ichor$cutoutAlpha(float threshold) {
        return Layers.alphaThreshold(threshold);
    }

    @Inject(method = "updateLightmap", at = @At("HEAD"), cancellable = true)
    private void ichor$customLightmap(float partialTicks, CallbackInfo ci) {
        if (lightmapUpdateNeeded && Colors.lightmap(mc.theWorld, torchFlickerX, partialTicks, lightmapColors)) {
            lightmapTexture.updateDynamicTexture();
            lightmapUpdateNeeded = false;
            ci.cancel();
        }
    }

    /** Vanilla's bytecode calls World's method, Forge's (compiled from source) WorldClient's. */
    @ModifyExpressionValue(method = "updateFogColor", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getSkyColor(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/util/Vec3;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getSkyColor(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/util/Vec3;")})
    private Vec3 ichor$fogSkyColor(Vec3 color) {
        return Colors.fogSky(color, mc.theWorld, mc.getRenderViewEntity());
    }

    @ModifyExpressionValue(method = "updateFogColor", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getFogColor(F)Lnet/minecraft/util/Vec3;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getFogColor(F)Lnet/minecraft/util/Vec3;")})
    private Vec3 ichor$fogColor(Vec3 color) {
        return Colors.fog(color, mc.theWorld, mc.getRenderViewEntity());
    }

    /** After the game has set the fog's colour for the clouds, water or lava, before it darkens it. */
    @Inject(method = "updateFogColor", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/EntityRenderer;fogColor2:F", opcode = Opcodes.GETFIELD, ordinal = 0))
    private void ichor$underwaterColor(float partialTicks, CallbackInfo ci) {
        float[] color = Colors.underwater(mc.theWorld, mc.getRenderViewEntity(), partialTicks, cloudFog);
        if (color != null) {
            fogColorRed = color[0];
            fogColorGreen = color[1];
            fogColorBlue = color[2];
        }
    }

    /** The distance fog's start, {@code farPlaneDistance * 0.75}. */
    @ModifyConstant(method = "setupFog", constant = @Constant(floatValue = 0.75f))
    private float ichor$fogStart(float share) {
        return Settings.fogStart(share);
    }

    /** The dimension's fog distance setting, for the terrain's distance fog. */
    @Inject(method = "setupFog", at = @At("TAIL"))
    private void ichor$fogDistance(int startCoords, float partialTicks, CallbackInfo ci) {
        WorldClient world = mc.theWorld;
        Entity view = mc.getRenderViewEntity();
        if (world != null && view != null && Settings.replaceFog(world.provider.getDimensionId(), farPlaneDistance,
                world.provider.doesXZShowFog((int) view.posX, (int) view.posZ))) {
            GlStateManager.setFogStart(Settings.fogStart());
            GlStateManager.setFogEnd(Settings.fogEnd());
        }
    }

    @ModifyReturnValue(method = "getFOVModifier", at = @At("RETURN"))
    private float ichor$zoom(float fov, @Local(argsOnly = true) boolean useFovSetting) {
        return useFovSetting ? Zoom.fov(fov) : fov;
    }

    @ModifyExpressionValue(method = "updateFovModifierHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/AbstractClientPlayer;getFovModifier()F"))
    private float ichor$dynamicFov(float modifier) {
        return Settings.fovModifier(modifier);
    }

    /** Minimal View Bobbing: the camera's bob left out, the hand's ({@code renderHand}'s own call) kept. */
    @WrapWithCondition(method = "setupCameraTransform", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;setupViewBobbing(F)V"))
    private boolean ichor$cameraBobbing(EntityRenderer renderer, float partialTicks) {
        return Settings.cameraBobbing();
    }

    /** HUD Frame Rate and FPS Counter. */
    @WrapOperation(method = "updateCameraAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderGameOverlay(F)V"))
    private void ichor$hud(GuiIngame hud, float partialTicks, Operation<Void> original) {
        Hud.overlay(mc, partialTicks, () -> original.call(hud, partialTicks));
    }

    @Inject(method = "renderRainSnow", at = @At("HEAD"), cancellable = true)
    private void ichor$rainSnow(float partialTicks, CallbackInfo ci) {
        if (!Settings.rainSnow()) {
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;fancyGraphics:Z"))
    private boolean ichor$fancyRain(boolean fancy) {
        return Settings.fancyRain(fancy);
    }
}
