package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;

/**
 * Fog Culling (as Sodium's): chunk sections that lie wholly past the end of the terrain's distance fog aren't drawn,
 * nor what is in them, as every pixel of them would come out the fog's colour. The game's fog is linear in the eye's
 * depth (OpenGL's default fog coordinate, which the renderer's shaders use too; a driver's radial fog is only ever
 * further), so a box is wholly in the fog when its nearest point along the view direction is at least the fog's end
 * away. The view direction and the eye's place come from the frustum's near plane, whose normal is the view
 * direction once normalized (the game normalizes its planes) and whose distance term carries the camera's offset from
 * the entity it follows (third person, view bobbing).
 * <p>
 * Each version's culling walk calls {@link #begin} with the frame's frustum and then asks {@link #fogged} of each
 * section; the walk is redone when the fog's end changes ({@link #changed}).
 */
public final class FogOcclusion {
    /** Blocks the fogged test adds around a box: a block's model may reach a little past its section. */
    private static final double MARGIN = 1.0;

    private static boolean active;
    private static float nx;
    private static float ny;
    private static float nz;
    private static double base;
    private static double end;
    /** The option and fog end the last {@link #begin} saw. */
    private static boolean lastOn;
    private static float lastEnd = Float.NaN;

    private FogOcclusion() {
    }

    /**
     * Before a walk: the near plane ({@code a, b, c, d}, normalized, in coordinates relative to the camera's entity at
     * {@code x, y, z}); false when nothing is culled (the setting is off, there's no fog).
     */
    public static boolean begin(float[] nearPlane, double x, double y, double z) {
        float fogEnd = Settings.terrainFogEnd();
        lastOn = Options.FOG_OCCLUSION.on();
        lastEnd = fogEnd;
        active = lastOn && Float.isFinite(fogEnd) && nearPlane != null;
        if (!active) {
            return false;
        }
        nx = nearPlane[0];
        ny = nearPlane[1];
        nz = nearPlane[2];
        // depth(p) = n . (p - camera) + d; the near distance (0.05) is left out, which only makes the test keep more.
        base = nearPlane[3] - (nx * x + ny * y + nz * z);
        end = fogEnd;
        return true;
    }

    /** Whether the setting or the fog's end changed since the last {@link #begin}: the walk must be done again. */
    public static boolean changed() {
        boolean on = Options.FOG_OCCLUSION.on();
        float fogEnd = Settings.terrainFogEnd();
        return on != lastOn || on && Float.compare(fogEnd, lastEnd) != 0;
    }

    /** Whether the box (world coordinates) is wholly past the fog's end, for the frame {@link #begin} saw. */
    public static boolean fogged(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (!active) {
            return false;
        }
        minX -= MARGIN;
        minY -= MARGIN;
        minZ -= MARGIN;
        maxX += MARGIN;
        maxY += MARGIN;
        maxZ += MARGIN;
        double nearest = nx * (nx > 0 ? minX : maxX) + ny * (ny > 0 ? minY : maxY) + nz * (nz > 0 ? minZ : maxZ) + base;
        return nearest >= end;
    }
}
