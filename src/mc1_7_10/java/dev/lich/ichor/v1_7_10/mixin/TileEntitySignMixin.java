package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.SignText;
import net.minecraft.tileentity.TileEntitySign;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Fast Sign Text: a sign's text as a display list, kept with the sign ({@link SignText}). */
@Mixin(TileEntitySign.class)
public abstract class TileEntitySignMixin implements SignText.Holder {
    @Unique
    private SignText ichor$text;

    @Override
    public SignText ichor$text() {
        return ichor$text;
    }

    @Override
    public void ichor$setText(SignText text) {
        ichor$text = text;
    }
}
