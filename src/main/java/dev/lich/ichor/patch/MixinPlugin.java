package dev.lich.ichor.patch;

import dev.lich.ichor.Ichor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * The Mixin config plugin of both versions' game patches: with OptiFine installed it applies none of them, as OptiFine
 * rewrites the same render code and the mod leaves the game to it (see {@link Ichor}). A Mixin whose name ends in
 * {@code ForgeMixin} applies only with Forge, one ending in {@code VanillaMixin} only without: for code Forge rewrites
 * so differently that no one injection point is in both.
 */
public final class MixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static Boolean off;

    private static boolean off() {
        if (off == null) {
            String optiFine = Ichor.optiFine();
            off = optiFine != null;
            if (off) {
                LOG.warn("Ichor's game patches are off: OptiFine is installed (" + optiFine + ")");
            }
        }
        return off;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (off()) {
            return false;
        }
        if (mixinClassName.endsWith("ForgeMixin")) {
            return FORGE;
        }
        if (mixinClassName.endsWith("VanillaMixin")) {
            return !FORGE;
        }
        return true;
    }

    private static final boolean FORGE = MixinPlugin.class.getClassLoader().getResource("net/minecraftforge/common/MinecraftForge.class") != null;

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
