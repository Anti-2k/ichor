package dev.lich.ichor.shaderpack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the game tells a shader pack about the world for a frame, filled in by each version's code ({@link PackUniforms}). */
public final class WorldState {
    public int dimension;
    /** Whether the sky has a sun (the overworld). */
    public boolean surface;
    public float partialTicks;
    public long worldTime;
    public int moonPhase;
    /** The sun's way round: 0 at noon, as {@code World.getCelestialAngle}. */
    public float celestialAngle;
    public float rainStrength;
    /** Where the game's coordinates have their origin as it draws; from {@link PackUniforms#camera} on the camera itself. */
    public double cameraX, cameraY, cameraZ;
    /** How far above that the eye is. */
    public float eyeHeight;
    /** The light at the eye, 0 to 240. */
    public int eyeBlockLight, eyeSkyLight;
    /** 0: air, 1: water, 2: lava. */
    public int eyeInWater;
    public float nightVision, blindness, screenBrightness;
    public boolean hideGui;
    public int renderDistanceChunks;
    public int heldItem, heldItemLight;
    public final float[] skyColor = new float[3];

    /** What a pack's own uniforms can ask of the player ({@link #flags}, in this order). */
    public static final List<String> FLAGS = List.of("is_alive", "is_burning", "is_child", "is_glowing", "is_hurt", "is_in_lava",
            "is_in_water", "is_invisible", "is_on_ground", "is_ridden", "is_riding", "is_sneaking", "is_sprinting", "is_wet");
    public final boolean[] flags = new boolean[FLAGS.size()];
    /** The biome the camera is in: its id, temperature and rainfall there, and what falls: 0 nothing, 1 rain, 2 snow. */
    public int biome;
    public float temperature, rainfall;
    public int precipitation;
    /** The game's biomes' ids by name, in capitals with underscores. */
    public final Map<String, Integer> biomes = new HashMap<>();
}
