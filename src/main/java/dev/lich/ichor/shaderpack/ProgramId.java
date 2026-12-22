package dev.lich.ichor.shaderpack;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A program a shader pack can have, by its files' name, with the one used in its place when the pack doesn't have it
 * (null: what it draws is drawn without a program, or the pass is left out). These are OptiFine's, and those Iris adds
 * that have something to draw on these versions.
 */
public record ProgramId(String name, Stage stage, ProgramId fallback) {
    /**
     * What a program is run for, in a frame's order: once at the start ({@code SETUP}) or for every frame, the shadow map and
     * passes over its colours, passes before the world, the world into the colour buffers, and the passes over it.
     */
    public enum Stage {
        SETUP("setup"), BEGIN("begin"), SHADOW("shadow"), SHADOWCOMP("shadowcomp"), PREPARE("prepare"), GBUFFERS("gbuffers"),
        DEFERRED("deferred"), COMPOSITE("composite"), FINAL("final");

        /** The name its programs begin with. */
        public final String prefix;

        Stage(String prefix) {
            this.prefix = prefix;
        }

        /** Whether its programs are numbered passes, run one after the other. */
        public boolean passes() {
            return this != SHADOW && this != GBUFFERS && this != FINAL;
        }
    }

    /** Passes a stage can have: {@code composite}, {@code composite1} ... {@code composite99}, as Iris has them. */
    private static final int PASSES = 100;
    private static final Map<String, ProgramId> ALL = new LinkedHashMap<>();

    static {
        passes(Stage.SETUP);
        passes(Stage.BEGIN);
    }

    public static final ProgramId SHADOW = add("shadow", Stage.SHADOW, null);
    public static final ProgramId SHADOW_SOLID = add("shadow_solid", Stage.SHADOW, SHADOW);
    public static final ProgramId SHADOW_CUTOUT = add("shadow_cutout", Stage.SHADOW, SHADOW);
    public static final ProgramId SHADOW_WATER = add("shadow_water", Stage.SHADOW, SHADOW);
    public static final ProgramId SHADOW_ENTITIES = add("shadow_entities", Stage.SHADOW, SHADOW);
    public static final ProgramId SHADOW_BLOCK = add("shadow_block", Stage.SHADOW, SHADOW);

    static {
        passes(Stage.SHADOWCOMP);
        passes(Stage.PREPARE);
    }

    public static final ProgramId BASIC = add("gbuffers_basic", Stage.GBUFFERS, null);
    public static final ProgramId TEXTURED = add("gbuffers_textured", Stage.GBUFFERS, BASIC);
    public static final ProgramId TEXTURED_LIT = add("gbuffers_textured_lit", Stage.GBUFFERS, TEXTURED);
    public static final ProgramId SKY_BASIC = add("gbuffers_skybasic", Stage.GBUFFERS, BASIC);
    public static final ProgramId SKY_TEXTURED = add("gbuffers_skytextured", Stage.GBUFFERS, TEXTURED);
    public static final ProgramId CLOUDS = add("gbuffers_clouds", Stage.GBUFFERS, TEXTURED);
    public static final ProgramId TERRAIN = add("gbuffers_terrain", Stage.GBUFFERS, TEXTURED_LIT);
    public static final ProgramId TERRAIN_SOLID = add("gbuffers_terrain_solid", Stage.GBUFFERS, TERRAIN);
    public static final ProgramId TERRAIN_CUTOUT_MIP = add("gbuffers_terrain_cutout_mip", Stage.GBUFFERS, TERRAIN);
    public static final ProgramId TERRAIN_CUTOUT = add("gbuffers_terrain_cutout", Stage.GBUFFERS, TERRAIN);
    public static final ProgramId DAMAGED_BLOCK = add("gbuffers_damagedblock", Stage.GBUFFERS, TERRAIN);
    public static final ProgramId BLOCK = add("gbuffers_block", Stage.GBUFFERS, TERRAIN);
    public static final ProgramId BLOCK_TRANSLUCENT = add("gbuffers_block_translucent", Stage.GBUFFERS, BLOCK);
    public static final ProgramId BEACON_BEAM = add("gbuffers_beaconbeam", Stage.GBUFFERS, TEXTURED);
    public static final ProgramId ITEM = add("gbuffers_item", Stage.GBUFFERS, TEXTURED_LIT);
    public static final ProgramId ENTITIES = add("gbuffers_entities", Stage.GBUFFERS, TEXTURED_LIT);
    public static final ProgramId ENTITIES_TRANSLUCENT = add("gbuffers_entities_translucent", Stage.GBUFFERS, ENTITIES);
    public static final ProgramId PARTICLES = add("gbuffers_particles", Stage.GBUFFERS, TEXTURED_LIT);
    public static final ProgramId ENTITIES_GLOWING = add("gbuffers_entities_glowing", Stage.GBUFFERS, ENTITIES);
    public static final ProgramId ARMOR_GLINT = add("gbuffers_armor_glint", Stage.GBUFFERS, TEXTURED);
    public static final ProgramId SPIDER_EYES = add("gbuffers_spidereyes", Stage.GBUFFERS, TEXTURED);
    public static final ProgramId HAND = add("gbuffers_hand", Stage.GBUFFERS, TEXTURED_LIT);
    public static final ProgramId WEATHER = add("gbuffers_weather", Stage.GBUFFERS, TEXTURED_LIT);
    public static final ProgramId WATER = add("gbuffers_water", Stage.GBUFFERS, TERRAIN);
    public static final ProgramId HAND_WATER = add("gbuffers_hand_water", Stage.GBUFFERS, HAND);

    static {
        passes(Stage.DEFERRED);
        passes(Stage.COMPOSITE);
    }

    public static final ProgramId FINAL = add("final", Stage.FINAL, null);

    private static void passes(Stage stage) {
        for (int i = 0; i < PASSES; i++) {
            add(i == 0 ? stage.prefix : stage.prefix + i, stage, null);
        }
    }

    private static ProgramId add(String name, Stage stage, ProgramId fallback) {
        ProgramId id = new ProgramId(name, stage, fallback);
        ALL.put(name, id);
        return id;
    }

    /** Every program, in the order they're loaded and the passes run. */
    public static Collection<ProgramId> all() {
        return Collections.unmodifiableCollection(ALL.values());
    }

    /** The program with this name, or null. */
    public static ProgramId of(String name) {
        return ALL.get(name);
    }

    @Override
    public String toString() {
        return name;
    }
}
