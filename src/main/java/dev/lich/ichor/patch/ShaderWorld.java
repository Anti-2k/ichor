package dev.lich.ichor.patch;

import dev.lich.ichor.Config;
import dev.lich.ichor.gl.GL;
import dev.lich.ichor.gl.State;
import dev.lich.ichor.gl.Terrain;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.shaderpack.Environment;
import dev.lich.ichor.shaderpack.GameTextures;
import dev.lich.ichor.shaderpack.PackUniforms;
import dev.lich.ichor.shaderpack.ProgramId;
import dev.lich.ichor.shaderpack.ShaderFiles;
import dev.lich.ichor.shaderpack.ShaderPack;
import dev.lich.ichor.shaderpack.ShadowCamera;
import dev.lich.ichor.shaderpack.WorldState;
import dev.lich.ichor.vk.PackDraws;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/**
 * The world drawn with a shader pack ({@link PackDraws}): what the game draws now, told from the profiler sections of
 * its world renderer, which both versions name alike ({@link #section}), and the pack's passes between them, in
 * OptiFine's order: sky, terrain, entities, particles, the hand, weather; the deferred passes; water and what else is
 * translucent; the composite passes and the final one into the window. Each version's {@code ShaderPacks} says what
 * the world is like and draws the hand early. Render thread.
 */
public final class ShaderWorld {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** The hand is drawn in the nearest eighth of the depth, so that packs can tell it from the world by it. */
    private static final float HAND_DEPTH = 0.125F;
    private static final double EIGHTH = Math.PI / 8;

    private static String chosen = Config.SHADER_PACK != null ? Config.SHADER_PACK : Options.shaderPack();
    /** Another pack was chosen, or other settings: the one in use is let go at the next frame. */
    private static boolean stale;
    private static boolean failed;
    private static String problem;
    private static ShaderPack pack;
    private static ShaderPack.World programs;
    private static PackDraws draws;
    private static PackUniforms uniforms;
    private static int dimension;
    /** Whether the world is going to the pack now, and whether the last world drawn did. */
    private static boolean drawing;
    private static boolean frame;
    private static WorldState world;
    /** Whether the shadow map is being drawn. */
    private static boolean shadows;
    private static final int[] viewport = new int[4];

    /** What the game's version knows: what a pack's numbers for things mean, and the textures. */
    public interface Game extends GameTextures {
        /** Reads the pack's ids for blocks, items and entities; what each block state's vertices carry ({@link Terrain#blocks}). */
        int[] ids(ShaderPack pack);

        /** Has every chunk section built again. */
        void rebuildChunks();
    }

    private ShaderWorld() {
    }

    /** Where the game's shader packs are. */
    public static Path directory() {
        return Options.gameDirectory().resolve("shaderpacks");
    }

    /** The pack that draws the world: its file in {@link #directory} (or a debug property's path), or "" for none. */
    public static String chosen() {
        return chosen;
    }

    public static Path path(String name) {
        Path path = Path.of(name);
        return path.isAbsolute() ? path : directory().resolve(name);
    }

    /** Draws the world with another pack from the next frame on, or with the same one's settings as they're saved now. */
    public static void choose(String name) {
        chosen = name;
        Options.shaderPack(name);
        stale = true;
        failed = false;
        problem = null;
    }

    /** What's wrong with the chosen pack, if it couldn't be used. */
    public static String problem() {
        return problem;
    }

    /** Whether there is a renderer that can draw with a pack. */
    public static boolean possible() {
        return GL.renderer != null;
    }

    /** Opens a pack with the player's settings for it; the caller closes it. */
    public static ShaderPack open(String name) throws IOException {
        Path path = path(name);
        ShaderFiles files = ShaderFiles.open(path);
        try {
            // 1.7.10 says it's 1.8.9 too: packs know the latter, and some refuse to draw on the former.
            return new ShaderPack(files, Environment.of(10809, GL.renderer == null ? 0 : GL.renderer.gpu.vendorId,
                    GL.renderer != null && GL.renderer.gpu.storage),
                    ShaderPack.loadSettings(path.toAbsolutePath().getParent(), files.name));
        } catch (IOException | RuntimeException e) {
            files.close();
            throw e;
        }
    }

    /** Whether the world is drawn with a pack. */
    public static boolean on() {
        return !chosen.isEmpty() && !failed && GL.renderer != null;
    }

    /** Lets go of the pack that drew until now. */
    private static void unload() {
        stale = false;
        if (GL.renderer != null && draws != null) {
            GL.renderer.setPack(null);
        }
        draws = null;
        programs = null;
        uniforms = null;
        if (pack != null) {
            try {
                pack.close();
            } catch (IOException e) {
                LOG.debug("Ichor: closing a shader pack", e);
            }
            pack = null;
        }
    }

    /** The sections' vertices with what a pack is told of their blocks, or (null) without: built again if that's new. */
    private static void blocks(int[] table, Game game) {
        if (!Arrays.equals(Terrain.blocks(), table)) {
            Terrain.blocks(table);
            game.rebuildChunks();
        }
    }

    /** Whether draws go to the pack now. */
    public static boolean drawing() {
        return drawing;
    }

    /** The start of the world's frame, before the game clears the window; {@code state} is filled in if a pack is {@link #on}. */
    public static void begin(WorldState state, Game game) {
        frame = false;
        if (stale) {
            unload();
        }
        if (!on()) {
            blocks(null, game);
            return;
        }
        // A frame the game gave up in the middle of (a crash screen) left it on.
        drawing = shadows = false;
        try {
            world = state;
            load(state.dimension, game);
            draws.resize(GL.renderer.targetWidth(), GL.renderer.targetHeight());
            uniforms.set("ichor_targetSize", GL.renderer.targetWidth(), GL.renderer.targetHeight());
            uniforms.frame(state, GL.renderer.targetWidth(), GL.renderer.targetHeight(), draws.centerDepth());
            draws.setActive(true);
            drawing = frame = true;
        } catch (IOException | RuntimeException e) {
            LOG.error("Ichor: the shader pack " + chosen + " can't be used; the world is drawn without it", e);
            failed = true;
            problem = e.getMessage() == null ? e.toString() : e.getMessage();
            unload();
            blocks(null, game);
        }
    }

    private static void load(int wanted, Game game) throws IOException {
        if (pack == null) {
            pack = open(chosen);
            LOG.info("Ichor: drawing the world with the shader pack {}", pack.name());
            blocks(game.ids(pack), game);
        }
        if (draws == null || dimension != wanted) {
            GL.renderer.setPack(null);
            draws = null;
            programs = pack.world(wanted);
            uniforms = new PackUniforms(programs.directives, pack.properties(), world);
            draws = new PackDraws(GL.renderer, pack, programs, uniforms, game);
            GL.renderer.setPack(draws);
            dimension = wanted;
        }
    }

    /** The resource packs were read again: their normal and specular maps may be others. */
    public static void resourcesChanged() {
        if (draws != null) {
            draws.resourcesChanged();
        }
    }

    /** The game's camera matrices are set: the pack's uniforms of them. */
    public static void camera() {
        if (drawing) {
            uniforms.camera(world, GL.state.modelview.top.clone(), GL.state.projection.top.clone());
            draws.begin();
        }
    }

    /**
     * Where the sun sees the world from, if the pack has a shadow map: what's drawn until {@link #endShadows} goes into
     * it, at the light's matrices. Null without one. Called once the camera's matrices are known, before the sky.
     */
    public static ShadowCamera beginShadows() {
        if (!drawing || !draws.hasShadows()) {
            return null;
        }
        shadows = true;
        draws.beginShadows();
        State s = GL.state;
        viewport[0] = s.viewportX;
        viewport[1] = s.viewportY;
        viewport[2] = s.viewportWidth;
        viewport[3] = s.viewportHeight;
        uniforms.set("ichor_targetSize", draws.shadowSize(), draws.shadowSize());
        GL.glViewport(0, 0, draws.shadowSize(), draws.shadowSize());
        GL.glMatrixMode(0x1701);
        GL.glPushMatrix();
        GL.glLoadIdentity();
        GL.glMultMatrixf(FloatBuffer.wrap(uniforms.shadow.projection));
        GL.glMatrixMode(0x1700);
        GL.glPushMatrix();
        GL.glLoadIdentity();
        GL.glMultMatrixf(FloatBuffer.wrap(uniforms.shadow.modelView));
        return uniforms.shadow;
    }

    /** Whether the pack's programs ask for a uniform that changes from one thing drawn to the next ({@link #thing}). */
    public static boolean wants(String uniform) {
        return drawing && draws.uses(uniform);
    }

    /** The id of the entity ({@code entityId}) or block entity ({@code blockEntityId}) drawn next, or -1 after it. */
    public static void thing(String uniform, int id) {
        if (drawing) {
            uniforms.set(uniform, id);
        }
    }

    /** What's drawn into the shadow map next: chunk sections without see-through texels, with them, or (null) anything else. */
    public static void shadowSections(Boolean cutout) {
        if (cutout == null) {
            draws.select(ProgramId.SHADOW_ENTITIES, "ENTITIES");
        } else {
            draws.select(cutout ? ProgramId.SHADOW_CUTOUT : ProgramId.SHADOW_SOLID, cutout ? "TERRAIN_CUTOUT" : "TERRAIN_SOLID");
        }
    }

    /** The shadow map's block entities come next; false where the pack wants none. */
    public static boolean shadowBlockEntities() {
        draws.select(ProgramId.SHADOW_BLOCK, "BLOCK_ENTITIES");
        return casts("shadowBlockEntities");
    }

    /** The shadow map's translucent blocks come next; false where the pack wants none. */
    public static boolean shadowTranslucent() {
        draws.select(ProgramId.SHADOW_WATER, "TERRAIN_TRANSLUCENT");
        draws.shadowTranslucent();
        return casts("shadowTranslucent");
    }

    /** Whether the pack wants something in its shadow map, by the property that turns it off. */
    public static boolean casts(String property) {
        return !Boolean.FALSE.equals(pack.properties().flag(property));
    }

    /** Whether the player is drawn into the shadow map: as the pack says, or as the other entities are. */
    public static boolean playerCasts() {
        Boolean player = pack.properties().flag("shadowPlayer");
        return player == null ? casts("shadowEntities") : player;
    }

    public static void endShadows() {
        shadows = false;
        GL.glMatrixMode(0x1701);
        GL.glPopMatrix();
        GL.glMatrixMode(0x1700);
        GL.glPopMatrix();
        GL.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        draws.endShadows();
        uniforms.set("ichor_targetSize", GL.renderer.targetWidth(), GL.renderer.targetHeight());
    }

    /** Whether the shadow map is being drawn: without name tags, flames and the game's round shadows. */
    public static boolean shadows() {
        return shadows;
    }

    /** Whether the pack draws entities' shadows, in place of the game's round ones. */
    public static boolean castsShadows() {
        return drawing && draws.hasShadows();
    }

    /** The profiler section the game's world renderer begins. */
    public static void section(String name) {
        if (!drawing) {
            return;
        }
        float[] fog = GL.state.fogColor;
        uniforms.set("fogColor", fog[0], fog[1], fog[2]);
        switch (name) {
            case "frustum", "frustrum" -> {
                draws.passes(ProgramId.Stage.PREPARE);
                draws.select(null, "NONE");
            }
            case "sky" -> draws.select(ProgramId.SKY_BASIC, "SKY");
            case "terrain" -> draws.select(ProgramId.TERRAIN, "TERRAIN_SOLID");
            case "global", "entities" -> draws.select(ProgramId.ENTITIES, "ENTITIES");
            case "blockentities" -> draws.select(ProgramId.BLOCK, "BLOCK_ENTITIES");
            case "destroyProgress" -> draws.select(ProgramId.DAMAGED_BLOCK, "DESTROY");
            case "weather" -> draws.select(ProgramId.WEATHER, "RAIN_SNOW");
            case "litParticles", "particles" -> draws.select(ProgramId.PARTICLES, "PARTICLES");
            case "water", "translucent" -> {
                draws.copyDepth(1);
                draws.passes(ProgramId.Stage.DEFERRED);
                draws.translucent();
                draws.select(ProgramId.WATER, "TERRAIN_TRANSLUCENT");
            }
            case "hand" -> {
                draws.passes(ProgramId.Stage.COMPOSITE);
                draws.finish();
                drawing = false;
            }
            default -> draws.select(null, "NONE");
        }
    }

    /** Before the hand, drawn with the world (ahead of the weather and the water) so that the passes see it. */
    public static void beginHand() {
        draws.copyDepth(2);
        draws.select(ProgramId.HAND, "HAND_SOLID");
        uniforms.set("currentRenderedItemId", uniforms.value("heldItemId"));
        GL.glMatrixMode(0x1701);
        GL.glPushMatrix();
        GL.glMatrixMode(0x1700);
        GL.glPushMatrix();
    }

    public static void endHand() {
        uniforms.set("currentRenderedItemId", 0);
        GL.glMatrixMode(0x1701);
        GL.glPopMatrix();
        GL.glMatrixMode(0x1700);
        GL.glPopMatrix();
    }

    /** Before the hand's perspective is multiplied to the projection. */
    public static void handProjection() {
        if (drawing) {
            GL.glScalef(1, 1, HAND_DEPTH);
        }
    }

    /** Whether the item in the hand is to be drawn: not after the passes, as it was before them. */
    public static boolean drawHandItem() {
        return drawing || !frame || !on();
    }

    /** Whether what covers the view (fire, water, the block the head is in) is drawn now: only over the finished picture. */
    public static boolean drawOverlays() {
        return !drawing;
    }

    /** Clouds: false where the pack draws its own. */
    public static boolean beginClouds() {
        if (!drawing) {
            return true;
        }
        if ("off".equals(pack.properties().values.get("clouds"))) {
            return false;
        }
        draws.select(ProgramId.CLOUDS, "CLOUDS");
        return true;
    }

    public static void endClouds() {
        if (drawing) {
            draws.select(null, "NONE");
        }
    }

    /** Whether the game's sun ({@code sun}) or moon ({@code moon}) is drawn: a pack may draw its own. */
    public static boolean drawsSky(String what) {
        if (drawing) {
            draws.stage(what.toUpperCase(Locale.ROOT));
        }
        return !drawing || !Boolean.FALSE.equals(pack.properties().flag(what));
    }

    /** Where the sky turns to the sun's angle: the pack's tilt of the sun's path first. */
    public static void tiltSun() {
        if (drawing && programs.directives.sunPathRotation != 0) {
            GL.glRotatef(programs.directives.sunPathRotation, 0, 0, 1);
        }
    }

    /**
     * Before the overworld's sky: a ring in the fog's colour from under the sky's plane down, and a floor. The game
     * leaves the horizon to the colour it clears the window with, but a pack's sky program has to run there too.
     */
    public static void horizon() {
        if (!drawing || !world.surface) {
            return;
        }
        State s = GL.state;
        boolean textured = s.texture2D[0];
        boolean culled = s.cullFace;
        boolean depth = s.depthMask;
        float[] color = s.color.clone();
        GL.glDisable(0x0DE1);
        GL.glDisable(0x0B44);
        GL.glDepthMask(false);
        GL.glColor3f(s.fogColor[0], s.fogColor[1], s.fogColor[2]);
        double radius = Math.min(256, world.renderDistanceChunks * 16);
        GL.glBegin(7);
        for (int i = 0; i < 8; i++) {
            double a = (2 * i - 1) * EIGHTH;
            double b = (2 * i + 1) * EIGHTH;
            double x1 = Math.cos(a) * radius;
            double z1 = Math.sin(a) * radius;
            double x2 = Math.cos(b) * radius;
            double z2 = Math.sin(b) * radius;
            GL.glVertex3d(x1, -16, z1);
            GL.glVertex3d(x1, 16, z1);
            GL.glVertex3d(x2, 16, z2);
            GL.glVertex3d(x2, -16, z2);
        }
        GL.glVertex3d(-radius, -16, -radius);
        GL.glVertex3d(radius, -16, -radius);
        GL.glVertex3d(radius, -16, radius);
        GL.glVertex3d(-radius, -16, radius);
        GL.glEnd();
        GL.glColor4f(color[0], color[1], color[2], color[3]);
        GL.glDepthMask(depth);
        if (culled) {
            GL.glEnable(0x0B44);
        }
        if (textured) {
            GL.glEnable(0x0DE1);
        }
    }
}
