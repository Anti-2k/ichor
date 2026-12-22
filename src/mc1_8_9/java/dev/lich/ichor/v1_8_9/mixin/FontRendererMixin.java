package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.pack.HdFont;
import dev.lich.ichor.patch.Glyphs;
import dev.lich.ichor.v1_8_9.pack.Fonts;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A letter's glBegin, glTexCoord, glVertex and glEnd calls go to {@link Glyphs}, which hands the renderer one quad.
 * Resource packs' HD fonts ({@link Fonts}): the texture swapped before the game reads it, and for a font that has one
 * the drawing and measuring done by {@link Fonts} with OptiFine's fractional widths.
 */
@Mixin(FontRenderer.class)
public abstract class FontRendererMixin implements Fonts.Holder {
    @Unique
    private HdFont ichor$hdFont;
    @Unique
    private ResourceLocation ichor$baseTexture;

    @Override
    public HdFont ichor$hdFont() {
        return ichor$hdFont;
    }

    @Override
    public void ichor$setHdFont(HdFont font) {
        ichor$hdFont = font;
    }

    @Override
    public ResourceLocation ichor$baseTexture() {
        return ichor$baseTexture;
    }

    @Override
    public void ichor$setBaseTexture(ResourceLocation location) {
        ichor$baseTexture = location;
    }

    @Redirect(method = {"renderDefaultChar", "renderUnicodeChar"}, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glBegin(I)V", remap = false))
    private void ichor$begin(int mode) {
        Glyphs.begin(mode);
    }

    @Redirect(method = {"renderDefaultChar", "renderUnicodeChar"}, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTexCoord2f(FF)V", remap = false))
    private void ichor$texCoord(float s, float t) {
        Glyphs.texCoord(s, t);
    }

    @Redirect(method = {"renderDefaultChar", "renderUnicodeChar"}, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glVertex3f(FFF)V", remap = false))
    private void ichor$vertex(float x, float y, float z) {
        Glyphs.vertex(x, y, z);
    }

    @Redirect(method = {"renderDefaultChar", "renderUnicodeChar"}, at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glEnd()V", remap = false))
    private void ichor$end() {
        Glyphs.end();
    }

    @Inject(method = "readFontTexture", at = @At("HEAD"))
    private void ichor$hdTexture(CallbackInfo ci) {
        Fonts.beforeRead((FontRenderer) (Object) this);
    }

    @Inject(method = "readFontTexture", at = @At("TAIL"))
    private void ichor$hdWidths(CallbackInfo ci) {
        Fonts.afterRead((FontRenderer) (Object) this);
    }

    @Inject(method = "getUnicodePageLocation", at = @At("RETURN"), cancellable = true)
    private void ichor$hdPage(int page, CallbackInfoReturnable<ResourceLocation> cir) {
        cir.setReturnValue(Fonts.page(page, cir.getReturnValue()));
    }

    @Inject(method = "renderDefaultChar", at = @At("HEAD"), cancellable = true)
    private void ichor$hdChar(int ch, boolean italic, CallbackInfoReturnable<Float> cir) {
        if (ichor$hdFont != null) {
            cir.setReturnValue(Fonts.renderDefaultChar((FontRenderer) (Object) this, ichor$hdFont, ch, italic));
        }
    }

    @Inject(method = "renderChar", at = @At("HEAD"), cancellable = true)
    private void ichor$hdSpace(char c, boolean italic, CallbackInfoReturnable<Float> cir) {
        if (ichor$hdFont != null && (c == ' ' || c == 160)) {
            cir.setReturnValue(Fonts.space((FontRenderer) (Object) this, ichor$hdFont, c));
        }
    }

    @Inject(method = "renderStringAtPos", at = @At("HEAD"), cancellable = true)
    private void ichor$hdString(String text, boolean shadow, CallbackInfo ci) {
        if (ichor$hdFont != null) {
            Fonts.renderStringAtPos((FontRenderer) (Object) this, ichor$hdFont, text, shadow);
            ci.cancel();
        }
    }

    @Inject(method = "getStringWidth", at = @At("HEAD"), cancellable = true)
    private void ichor$hdStringWidth(String text, CallbackInfoReturnable<Integer> cir) {
        if (ichor$hdFont != null) {
            cir.setReturnValue(Fonts.stringWidth((FontRenderer) (Object) this, ichor$hdFont, text));
        }
    }

    @Inject(method = "getCharWidth", at = @At("HEAD"), cancellable = true)
    private void ichor$hdCharWidth(char c, CallbackInfoReturnable<Integer> cir) {
        if (ichor$hdFont != null) {
            cir.setReturnValue(Fonts.charWidth((FontRenderer) (Object) this, ichor$hdFont, c));
        }
    }

    @Inject(method = "drawString(Ljava/lang/String;FFIZ)I", at = @At("HEAD"))
    private void ichor$blendBegin(String text, float x, float y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        Fonts.blendBegin((FontRenderer) (Object) this);
    }

    @Inject(method = "drawString(Ljava/lang/String;FFIZ)I", at = @At("RETURN"))
    private void ichor$blendEnd(String text, float x, float y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        Fonts.blendEnd((FontRenderer) (Object) this);
    }

    @Inject(method = "drawSplitString", at = @At("HEAD"))
    private void ichor$splitBlendBegin(String text, int x, int y, int width, int color, CallbackInfo ci) {
        Fonts.blendBegin((FontRenderer) (Object) this);
    }

    @Inject(method = "drawSplitString", at = @At("RETURN"))
    private void ichor$splitBlendEnd(String text, int x, int y, int width, int color, CallbackInfo ci) {
        Fonts.blendEnd((FontRenderer) (Object) this);
    }
}
