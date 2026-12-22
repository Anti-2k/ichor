package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_7_10.BetterGrass;
import dev.lich.ichor.v1_7_10.BetterSnow;
import dev.lich.ichor.v1_7_10.pack.Colors;
import dev.lich.ichor.v1_7_10.pack.Natural;
import dev.lich.ichor.v1_7_10.pack.ConnectedTextures;
import dev.lich.ichor.v1_7_10.pack.Panes;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.block.Block;
import net.minecraft.block.BlockPane;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockStem;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Better Grass ({@link BetterGrass}) in the game's standard block renderers, Better Snow ({@link BetterSnow}), and
 * connected textures ({@link ConnectedTextures}) and Natural Textures ({@link Natural}) for every face drawn through
 * {@code renderFace*}, connected textures on glass panes
 * ({@link Panes}), and resource packs' custom colours ({@link Colors}) where OptiFine 1.7.10 applies them.
 */
@Mixin(RenderBlocks.class)
public abstract class RenderBlocksMixin implements BetterGrass.Mark {
    @Shadow
    public IBlockAccess blockAccess;
    @Shadow
    public IIcon overrideBlockTexture;

    @Unique
    private int ichor$tinted = -1;

    @Override
    public int ichor$tinted() {
        return ichor$tinted;
    }

    @Override
    public void ichor$tinted(int side) {
        ichor$tinted = side;
    }

    @Inject(method = {"renderStandardBlockWithAmbientOcclusion", "renderStandardBlockWithAmbientOcclusionPartial",
            "renderStandardBlockWithColorMultiplier"}, at = @At("HEAD"))
    private void ichor$start(Block block, int x, int y, int z, float r, float g, float b, CallbackInfoReturnable<Boolean> cir) {
        BetterGrass.start((RenderBlocks) (Object) this);
    }

    @WrapOperation(method = {"renderStandardBlockWithAmbientOcclusion", "renderStandardBlockWithAmbientOcclusionPartial",
            "renderStandardBlockWithColorMultiplier"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderBlocks;getBlockIcon(Lnet/minecraft/block/Block;Lnet/minecraft/world/IBlockAccess;IIII)Lnet/minecraft/util/IIcon;"))
    private IIcon ichor$betterGrass(RenderBlocks renderer, Block block, IBlockAccess world, int x, int y, int z, int side,
                                       Operation<IIcon> original) {
        return BetterGrass.side(renderer, original.call(renderer, block, world, x, y, z, side), block, world, x, y, z, side);
    }

    @ModifyVariable(method = "renderFaceYNeg", at = @At("HEAD"), argsOnly = true)
    private IIcon ichor$ctmDown(IIcon icon, Block block, double x, double y, double z) {
        return ichor$ctm(icon, block, x, y, z, 0);
    }

    @ModifyVariable(method = "renderFaceYPos", at = @At("HEAD"), argsOnly = true)
    private IIcon ichor$ctmUp(IIcon icon, Block block, double x, double y, double z) {
        return ichor$ctm(icon, block, x, y, z, 1);
    }

    @ModifyVariable(method = "renderFaceZNeg", at = @At("HEAD"), argsOnly = true)
    private IIcon ichor$ctmNorth(IIcon icon, Block block, double x, double y, double z) {
        return ichor$ctm(icon, block, x, y, z, 2);
    }

    @ModifyVariable(method = "renderFaceZPos", at = @At("HEAD"), argsOnly = true)
    private IIcon ichor$ctmSouth(IIcon icon, Block block, double x, double y, double z) {
        return ichor$ctm(icon, block, x, y, z, 3);
    }

    @ModifyVariable(method = "renderFaceXNeg", at = @At("HEAD"), argsOnly = true)
    private IIcon ichor$ctmWest(IIcon icon, Block block, double x, double y, double z) {
        return ichor$ctm(icon, block, x, y, z, 4);
    }

    @ModifyVariable(method = "renderFaceXPos", at = @At("HEAD"), argsOnly = true)
    private IIcon ichor$ctmEast(IIcon icon, Block block, double x, double y, double z) {
        return ichor$ctm(icon, block, x, y, z, 5);
    }

    @Unique
    private IIcon ichor$ctm(IIcon icon, Block block, double x, double y, double z, int side) {
        if (overrideBlockTexture != null) {
            return icon;
        }
        icon = ConnectedTextures.icon(blockAccess, block, (int) x, (int) y, (int) z, side, icon);
        if (Natural.begin((RenderBlocks) (Object) this, icon, (int) x, (int) y, (int) z, side)) {
            ichor$naturalSide = side;
        }
        return icon;
    }

    /** The face whose uvRotate Natural Textures set, or -1. */
    @Unique
    private int ichor$naturalSide = -1;

    @Unique
    private void ichor$naturalEnd() {
        if (ichor$naturalSide >= 0) {
            Natural.end((RenderBlocks) (Object) this, ichor$naturalSide);
            ichor$naturalSide = -1;
        }
    }

    @Inject(method = "renderFaceYNeg", at = @At("RETURN"))
    private void ichor$naturalDownEnd(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
        ichor$naturalEnd();
    }

    @Inject(method = "renderFaceYPos", at = @At("RETURN"))
    private void ichor$naturalUpEnd(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
        ichor$naturalEnd();
    }

    @Inject(method = "renderFaceZNeg", at = @At("RETURN"))
    private void ichor$naturalNorthEnd(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
        ichor$naturalEnd();
    }

    @Inject(method = "renderFaceZPos", at = @At("RETURN"))
    private void ichor$naturalSouthEnd(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
        ichor$naturalEnd();
    }

    @Inject(method = "renderFaceXNeg", at = @At("RETURN"))
    private void ichor$naturalWestEnd(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
        ichor$naturalEnd();
    }

    @Inject(method = "renderFaceXPos", at = @At("RETURN"))
    private void ichor$naturalEastEnd(Block block, double x, double y, double z, IIcon icon, CallbackInfo ci) {
        ichor$naturalEnd();
    }


    @Inject(method = "renderBlockPane", at = @At("HEAD"))
    private void ichor$barsStart(BlockPane block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        Panes.barsStart();
    }

    @Inject(method = "renderBlockPane", at = @At("RETURN"))
    private void ichor$bars(BlockPane block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        Panes.bars((RenderBlocks) (Object) this, block, x, y, z);
    }

    @Inject(method = "renderBlockStainedGlassPane", at = @At("HEAD"), cancellable = true)
    private void ichor$panes(Block block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        if (Panes.render((RenderBlocks) (Object) this, block, x, y, z)) {
            cir.setReturnValue(true);
        }
    }

    @WrapOperation(method = {"renderStandardBlock", "renderCrossedSquares", "renderBlockVine"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/Block;colorMultiplier(Lnet/minecraft/world/IBlockAccess;III)I"))
    private int ichor$blockColor(Block block, IBlockAccess world, int x, int y, int z, Operation<Integer> original) {
        return Colors.block(block, world, x, y, z);
    }

    @WrapOperation(method = "renderBlockDoublePlant", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockDoublePlant;colorMultiplier(Lnet/minecraft/world/IBlockAccess;III)I"))
    private int ichor$doublePlantColor(BlockDoublePlant block, IBlockAccess world, int x, int y, int z, Operation<Integer> original) {
        return Colors.block(block, world, x, y, z);
    }

    @WrapOperation(method = "renderBlockLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/Block;colorMultiplier(Lnet/minecraft/world/IBlockAccess;III)I"))
    private int ichor$fluidColor(Block block, IBlockAccess world, int x, int y, int z, Operation<Integer> original) {
        return Colors.fluid(block, world, x, y, z);
    }

    @WrapOperation(method = "renderBlockStem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockStem;colorMultiplier(Lnet/minecraft/world/IBlockAccess;III)I"))
    private int ichor$stemColor(BlockStem block, IBlockAccess world, int x, int y, int z, Operation<Integer> original) {
        return Colors.stem(original.call(block, world, x, y, z), world, x, y, z);
    }

    @WrapOperation(method = "renderBlockLilyPad", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;getBlockColor()I"))
    private int ichor$lilypadColor(Block block, Operation<Integer> original) {
        return Colors.lilypad(original.call(block));
    }

    @WrapOperation(method = "renderBlockRedstoneWire", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V"))
    private void ichor$redstoneColor(Tessellator tessellator, float r, float g, float b, Operation<Void> original,
                                        @Local(argsOnly = true, ordinal = 0) int x, @Local(argsOnly = true, ordinal = 1) int y,
                                        @Local(argsOnly = true, ordinal = 2) int z) {
        Colors.redstoneWire(tessellator, r, g, b, blockAccess, x, y, z);
    }

    @Inject(method = "renderBlockCauldron", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/BlockLiquid;getLiquidIcon(Ljava/lang/String;)Lnet/minecraft/util/IIcon;"))
    private void ichor$cauldronWater(net.minecraft.block.BlockCauldron block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        Colors.cauldronWater(blockAccess, x, y, z);
    }

    @Inject(method = "renderBlockByRenderType", at = @At("HEAD"))
    private void ichor$betterSnow(Block block, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        BetterSnow.draw((RenderBlocks) (Object) this, block, x, y, z);
    }
}
