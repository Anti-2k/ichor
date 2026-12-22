package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.lich.ichor.gl.SpriteFrames;
import dev.lich.ichor.patch.SpriteImages;
import dev.lich.ichor.v1_8_9.BakedChests;
import dev.lich.ichor.v1_8_9.SpriteLoads;
import dev.lich.ichor.v1_8_9.TextureFrames;
import dev.lich.ichor.v1_8_9.pack.ConnectedTextures;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import dev.lich.ichor.v1_8_9.pack.Items;
import net.minecraft.client.renderer.texture.IIconCreator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * The animated texture settings: a sprite whose kind is off keeps its current frame. The animated sprites' frames go to
 * the renderer once the atlas is stitched, and a tick's copies of them are recorded together ({@link TextureFrames}). Resource packs' connected texture
 * tiles in the block atlas ({@link ConnectedTextures}), files by their own paths.
 */
@Mixin(TextureMap.class)
public abstract class TextureMapMixin {
    @Shadow
    @Final
    private Map<String, TextureAtlasSprite> mapRegisteredSprites;
    @Shadow
    @Final
    private Map<String, TextureAtlasSprite> mapUploadedSprites;
    @Shadow
    @Final
    private String basePath;

    @Shadow
    @Final
    private List<TextureAtlasSprite> listAnimatedSprites;

    @Inject(method = "updateAnimations", at = @At("HEAD"))
    private void ichor$tickStarted(CallbackInfo ci) {
        SpriteFrames.tickStarted();
        TextureFrames.tickStarted(((TextureMap) (Object) this).getGlTextureId());
    }

    @Inject(method = "updateAnimations", at = @At("TAIL"))
    private void ichor$tickEnded(CallbackInfo ci) {
        SpriteFrames.tickEnded();
    }

    @Inject(method = "loadTextureAtlas", at = @At("TAIL"))
    private void ichor$framesStitched(IResourceManager resources, CallbackInfo ci) {
        SpriteImages.finished(basePath);
        TextureFrames.stitched(((TextureMap) (Object) this).getGlTextureId(), basePath.equals("textures"), listAnimatedSprites);
    }

    @WrapWithCondition(method = "updateAnimations", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;updateAnimation()V"))
    private boolean ichor$animate(TextureAtlasSprite sprite) {
        return TextureFrames.animate(((TextureMap) (Object) this).getGlTextureId(), sprite);
    }

    /** Once the block models' sprites are registered (the game and Forge register them before this). */
    @Inject(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getGLMaximumTextureSize()I"))
    private void ichor$packSprites(IResourceManager resources, CallbackInfo ci) {
        if (basePath.equals("textures")) {
            ConnectedTextures.load(mapRegisteredSprites, resources);
            Items.load((TextureMap) (Object) this, resources);
            BakedChests.register((TextureMap) (Object) this, mapRegisteredSprites);
        }
        SpriteLoads.prefetch((TextureMap) (Object) this, mapRegisteredSprites, resources);
    }

    /** The game opens a sprite's resource: its next image read is of it ({@link SpriteImages}). */
    @Redirect(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/IResourceManager;getResource(Lnet/minecraft/util/ResourceLocation;)Lnet/minecraft/client/resources/IResource;"))
    private IResource ichor$spriteResource(IResourceManager resources, ResourceLocation location) throws IOException {
        SpriteImages.requested(location);
        return resources.getResource(location);
    }

    /** A sprite's image, decoded on a worker thread already if it was started ({@link SpriteImages}). */
    @Redirect(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureUtil;readBufferedImage(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;"))
    private BufferedImage ichor$spriteImage(InputStream in) throws IOException {
        return SpriteImages.read(in);
    }

    @Inject(method = "loadTextureAtlas", at = @At("TAIL"))
    private void ichor$stitched(IResourceManager resources, CallbackInfo ci) {
        if (basePath.equals("textures")) {
            ConnectedTextures.stitched(mapUploadedSprites.values());
        }
        Emissive.stitched(basePath, mapUploadedSprites);
    }

    @Inject(method = "loadSprites", at = @At("HEAD"))
    private void ichor$spritesStarted(IResourceManager resources, IIconCreator creator, CallbackInfo ci) {
        Emissive.atlasStarted(resources, basePath);
    }

    /** Each sprite's emissive one registered with it ({@link Emissive}). */
    @Inject(method = "registerSprite", at = @At("RETURN"))
    private void ichor$emissiveSprite(ResourceLocation location, CallbackInfoReturnable<TextureAtlasSprite> cir) {
        Emissive.registered((TextureMap) (Object) this, basePath, location);
    }

    @Inject(method = "completeResourceLocation", at = @At("HEAD"), cancellable = true)
    private void ichor$packPath(ResourceLocation name, int mipmap, CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation location = ConnectedTextures.location(name, mipmap);
        if (location != null) {
            cir.setReturnValue(location);
        }
    }
}
