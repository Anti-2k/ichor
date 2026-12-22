package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.Settings;
import net.minecraft.world.ColorizerFoliage;
import net.minecraft.world.ColorizerGrass;
import net.minecraft.world.biome.BiomeGenBase;

/**
 * Swamp Colors on 1.7.10: with it off, swamps' grass and leaves get the colours of their temperature and rainfall from
 * the colour maps, as every other biome's ({@code BiomeGenSwampMixin}), and their water no tint.
 */
public final class Swamp {
    private Swamp() {
    }

    public static boolean colors() {
        return Settings.swampColors();
    }

    /** Sets swamps' water tint, which the game reads from the biome's field; at the start and when the setting changes. */
    public static void applyWater() {
        BiomeGenBase.swampland.waterColorMultiplier = Settings.swampWater();
    }

    /** {@code BiomeGenBase.getBiomeGrassColor}, which swamps override. */
    public static int grass(BiomeGenBase biome, int x, int y, int z) {
        return ColorizerGrass.getGrassColor(Math.clamp(biome.getFloatTemperature(x, y, z), 0.0f, 1.0f),
                Math.clamp(biome.getFloatRainfall(), 0.0f, 1.0f));
    }

    /** {@code BiomeGenBase.getBiomeFoliageColor}, which swamps override. */
    public static int foliage(BiomeGenBase biome, int x, int y, int z) {
        return ColorizerFoliage.getFoliageColor(Math.clamp(biome.getFloatTemperature(x, y, z), 0.0f, 1.0f),
                Math.clamp(biome.getFloatRainfall(), 0.0f, 1.0f));
    }
}
