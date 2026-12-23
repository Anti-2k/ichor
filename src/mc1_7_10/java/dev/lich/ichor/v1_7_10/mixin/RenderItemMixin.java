package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.lich.ichor.patch.HudCache;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Dropped Items setting: 3D or flat items on the ground, which the game picks by its Graphics setting.
 * The methods are named as they run: vanilla's {@code renderDroppedItem} by its SRG name, and Forge's, which takes
 * the body over (one more parameter) and keeps its source name. And custom items' glints in the GUI ({@link Items}):
 * the game's and Forge's both draw it with {@code renderGlint}, for the stack {@code renderItemAndEffectIntoGUI} draws.
 * In the HUD's image it has one layer ({@link HudCache#glintLayers}).
 */
@Mixin(RenderItem.class)
public abstract class RenderItemMixin {
    @ModifyExpressionValue(method = {"func_77020_a", "renderDroppedItem"}, remap = false,
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;fancyGraphics:Z", remap = true))
    private boolean ichor$fancyItems(boolean game) {
        return Settings.fancyItems(game);
    }

    @Inject(method = "renderItemAndEffectIntoGUI", at = @At("HEAD"))
    private void ichor$guiStarted(FontRenderer font, TextureManager textures, ItemStack stack, int x, int y, CallbackInfo ci) {
        Items.guiStarted(stack);
    }

    @Inject(method = "renderItemAndEffectIntoGUI", at = @At("RETURN"))
    private void ichor$guiDone(FontRenderer font, TextureManager textures, ItemStack stack, int x, int y, CallbackInfo ci) {
        Items.guiDone();
    }

    @Inject(method = "renderGlint", at = @At("HEAD"), cancellable = true)
    private void ichor$guiGlint(int seed, int x, int y, int width, int height, CallbackInfo ci) {
        if (Items.glintGui(x, y, ((RenderItem) (Object) this).zLevel)) {
            ci.cancel();
        }
    }

    /** Not required: without it the glint in the HUD's image is only brighter. */
    @ModifyConstant(method = "renderGlint", constant = @Constant(intValue = 2), require = 0)
    private int ichor$glintLayers(int layers) {
        return HudCache.glintLayers(layers);
    }
}
