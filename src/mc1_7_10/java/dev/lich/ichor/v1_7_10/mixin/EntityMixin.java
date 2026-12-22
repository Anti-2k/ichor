package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.pack.RandomMobs;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The Entity Distance setting: the distance an entity's own render range is tested against, scaled. Where the entity
 * spawned, for random entity textures ({@link RandomMobs}).
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements RandomMobs.Spawned {
    @Unique
    private RandomMobs.Spawn ichor$spawn;

    @Override
    public RandomMobs.Spawn ichor$spawn() {
        return ichor$spawn;
    }

    @Override
    public void ichor$setSpawn(RandomMobs.Spawn spawn) {
        ichor$spawn = spawn;
    }

    @ModifyArg(method = "isInRangeToRender3d", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;isInRangeToRenderDist(D)Z"))
    private double ichor$entityDistance(double distanceSq) {
        return Settings.entityDistanceSq(distanceSq);
    }
}
