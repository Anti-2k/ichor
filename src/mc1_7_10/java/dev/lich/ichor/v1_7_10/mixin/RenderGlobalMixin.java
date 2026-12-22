package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.v1_7_10.Clouds;
import dev.lich.ichor.v1_7_10.Draws;
import dev.lich.ichor.v1_7_10.Sky;
import dev.lich.ichor.v1_7_10.pack.Colors;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.util.Vec3;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The sky and the clouds: fancy clouds from the cached mesh ({@link Clouds}), Fast or Fancy as the Clouds setting says
 * (the game picks by its Graphics setting), the cloud height, and the Sky, Sun & Moon and Stars settings; resource
 * packs' sky and particle colours ({@link Colors}).
 */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    @Shadow
    private WorldClient theWorld;
    @Shadow
    private int glSkyList;
    @Shadow
    private int glSkyList2;

    @Inject(method = "renderCloudsFancy", at = @At("HEAD"), cancellable = true)
    private void ichor$cachedClouds(float partialTicks, CallbackInfo ci) {
        if (Clouds.renderFancy((RenderGlobal) (Object) this, partialTicks)) {
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = "renderClouds", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;fancyGraphics:Z"))
    private boolean ichor$fancyClouds(boolean fancy) {
        return Settings.fancyClouds(fancy);
    }

    @ModifyArg(method = "loadRenderers", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/BlockLeaves;setGraphicsLevel(Z)V"))
    private boolean ichor$leaves(boolean fancy) {
        return Settings.fancyLeaves(fancy);
    }

    @ModifyExpressionValue(method = "renderClouds", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/WorldProvider;getCloudHeight()F"))
    private float ichor$cloudHeight(float height) {
        return Settings.cloudHeight(height);
    }

    @WrapWithCondition(method = "renderSky", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glCallList(I)V", remap = false))
    private boolean ichor$skyList(int list) {
        return Settings.drawSkyPart(list == glSkyList || list == glSkyList2);
    }

    @ModifyExpressionValue(method = "renderSky", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/WorldProvider;calcSunriseSunsetColors(FF)[F"))
    private float[] ichor$sunrise(float[] colours) {
        return Settings.sunriseColours(colours);
    }

    /** The sun: the third Tessellator draw of renderSky, after the End's sky and the sunrise. */
    @WrapOperation(method = "renderSky", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()I", ordinal = 2))
    private int ichor$sun(Tessellator tessellator, Operation<Integer> draw) {
        return Settings.sunMoon() && ShaderWorld.drawsSky("sun") ? draw.call(tessellator) : Draws.discard(tessellator);
    }

    /** The moon: the fourth. */
    @WrapOperation(method = "renderSky", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()I", ordinal = 3))
    private int ichor$moon(Tessellator tessellator, Operation<Integer> draw) {
        return Settings.sunMoon() && ShaderWorld.drawsSky("moon") ? draw.call(tessellator) : Draws.discard(tessellator);
    }

    /** The box below the horizon (the fifth draw), part of the sky. */
    @WrapOperation(method = "renderSky", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()I", ordinal = 4))
    private int ichor$voidBox(Tessellator tessellator, Operation<Integer> draw) {
        return Settings.drawSkyPart(true) ? draw.call(tessellator) : Draws.discard(tessellator);
    }

    /** Resource packs' custom sky, drawn where the game turns to the sun's angle (before the sun, moon and stars). */
    @Inject(method = "renderSky", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getCelestialAngle(F)F", ordinal = 1))
    private void ichor$customSky(float partialTicks, CallbackInfo ci) {
        Sky.custom(theWorld, partialTicks);
        ShaderWorld.tiltSun();
    }

    @ModifyExpressionValue(method = "renderSky", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getSkyColor(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/util/Vec3;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getSkyColor(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/util/Vec3;")})
    private Vec3 ichor$skyColor(Vec3 color) {
        return Colors.sky(color, theWorld);
    }

    @Inject(method = "doSpawnParticle", at = @At("RETURN"))
    private void ichor$particleColor(String name, double x, double y, double z, double dx, double dy, double dz,
                                        CallbackInfoReturnable<EntityFX> cir) {
        Colors.particle(name, cir.getReturnValue(), x, y, z);
    }

    @ModifyExpressionValue(method = "renderSky", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getStarBrightness(F)F"))
    private float ichor$stars(float brightness) {
        return Settings.starBrightness(brightness);
    }
}
