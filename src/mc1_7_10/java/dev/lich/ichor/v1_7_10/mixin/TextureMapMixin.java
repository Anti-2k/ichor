package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.lich.ichor.gl.SpriteFrames;
import dev.lich.ichor.patch.SpriteImages;
import dev.lich.ichor.v1_7_10.BakedChests;
import dev.lich.ichor.v1_7_10.SpriteLoads;
import dev.lich.ichor.v1_7_10.TextureFrames;
import dev.lich.ichor.v1_7_10.pack.ConnectedTextures;
import dev.lich.ichor.v1_7_10.pack.Items;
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
    private int textureType;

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
        SpriteImages.finished(textureType == 0 ? "blocks" : "items");
        TextureFrames.stitched(((TextureMap) (Object) this).getGlTextureId(), textureType == 0, listAnimatedSprites);
    }

    @WrapWithCondition(method = "updateAnimations", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;updateAnimation()V"))
    private boolean ichor$animate(TextureAtlasSprite sprite) {
        return TextureFrames.animate(((TextureMap) (Object) this).getGlTextureId(), sprite);
    }

    /**
     * After the blocks have registered their icons: Forge (and OptiFine) register them at the start of
     * {@code loadTextureAtlas}, clearing the map, so the rules' tiles and the sprites they match by are added after.
     */
    @Inject(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getGLMaximumTextureSize()I"))
    private void ichor$packSprites(IResourceManager resources, CallbackInfo ci) {
        if (textureType == 0) {
            ConnectedTextures.load(mapRegisteredSprites, resources);
            BakedChests.register(mapRegisteredSprites);
        }
        Items.load((TextureMap) (Object) this, mapRegisteredSprites, textureType, resources);
        SpriteLoads.prefetch((TextureMap) (Object) this, mapRegisteredSprites, resources);
    }

    /** The game opens a sprite's resource: its next image read is of it ({@link SpriteImages}). */
    @Redirect(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/IResourceManager;getResource(Lnet/minecraft/util/ResourceLocation;)Lnet/minecraft/client/resources/IResource;"))
    private IResource ichor$spriteResource(IResourceManager resources, ResourceLocation location) throws IOException {
        SpriteImages.requested(location);
        return resources.getResource(location);
    }

    /** A sprite's image, decoded on a worker thread already if it was started ({@link SpriteImages}). */
    @Redirect(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Ljavax/imageio/ImageIO;read(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;", remap = false))
    private BufferedImage ichor$spriteImage(InputStream in) throws IOException {
        return SpriteImages.read(in);
    }

    @Inject(method = "completeResourceLocation", at = @At("HEAD"), cancellable = true)
    private void ichor$packPath(ResourceLocation name, int mipmap, CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation location = ConnectedTextures.location(name, mipmap);
        if (location == null) {
            location = BakedChests.location(name, mipmap);
        }
        if (location != null) {
            cir.setReturnValue(location);
        }
    }
}
