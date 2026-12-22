package dev.lich.ichor.v1_7_10.chunk;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.FogOcclusion;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderList;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.culling.ClippingHelper;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.util.RenderDistanceSorter;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.chunk.Chunk;

import java.util.Arrays;

/**
 * Occlusion culling for 1.7.10's chunk sections, as 1.8 does it: instead of testing every section against the frustum
 * each frame ({@code RenderGlobal.clipRenderersByFrustum}) and walking all of them twice to draw
 * ({@code renderSortedRenderers}), the sections the camera can see are found by a breadth-first walk from the
 * camera's section through the open space: into a neighbour only when it's in the frustum, through a face that one
 * of the faces the walk came in by sees ({@link Visibility}), and only away from the camera, as a line of sight goes
 * (Sodium's rules; 1.8's walk goes on only from the first face a section is reached by, and misses one now and then).
 * Caves under the ground and the far side of hills are never reached, and the walk visits the sections near to far,
 * the order the game draws them in (opaque front to back, translucent back to front).
 * <p>
 * The game's {@code isInFrustum} flag is kept true for the sections found and false for the rest, as the builds
 * are queued by it ({@code RenderSorter}). The walk is done again only when the camera or its frustum moved or a
 * section was built or moved; a still camera reuses the last frame's sections.
 * <p>
 * Sections wholly in the fog are left out of what's drawn ({@link FogOcclusion}), though the walk goes on through them.
 */
public final class Culling {
    private static final int DOWN = 0;
    private static final int UP = 1;
    private static final int NORTH = 2;
    private static final int SOUTH = 3;
    private static final int WEST = 4;
    private static final int EAST = 5;
    private static final int ALL_FACES = 63;
    private static final int[] DX = {0, 0, 0, 0, -1, 1};
    private static final int[] DY = {-1, 1, 0, 0, 0, 0};
    private static final int[] DZ = {0, 0, -1, 1, 0, 0};
    /** How far the game's section bounds reach past the section ({@code WorldRenderer.rendererBoundingBox}). */
    private static final int BOUNDS_MARGIN = 6;

    /** Per section, by {@code chunkIndex}: its faces' visibility. */
    private static long[] visibility = new long[0];
    /** Per section, by index in {@code worldRenderers}: the walk that last reached it. */
    private static int[] seen = new int[0];
    private static int walk;
    /** Per section the walk reached: the faces it came in by, until it goes on from there (0: out of the frustum). */
    private static byte[] entered = new byte[0];
    /** The walk's queue of section indices. */
    private static int[] queue = new int[0];
    /** Per section, by index in {@code worldRenderers}: the last walk that found it (drew it). */
    private static int[] found = new int[0];
    private static WorldRenderer[] sections = new WorldRenderer[0];
    private static int sectionsWide;
    private static int sectionsTall;
    private static int sectionsDeep;
    /** The sections found, in the order the walk reached them. */
    private static WorldRenderer[] visible = new WorldRenderer[0];
    private static int visibleCount;
    /** Whether this frame's sections came from the walk (false: the game's frustum test ran). */
    private static boolean active;
    /** Whether the game's {@code isInFrustum} flags may be set on sections outside {@link #visible}. */
    private static boolean flagsStale = true;
    private static boolean dirty = true;
    private static double cameraX;
    private static double cameraY;
    private static double cameraZ;
    private static final float[] planes = new float[24];

    private Culling() {
    }

    public static boolean on() {
        return Options.OCCLUSION_CULLING.on();
    }

    /** At the end of {@code RenderGlobal.loadRenderers}: new sections, none built. */
    public static void reset(RenderGlobal global) {
        int sections = global.worldRenderers == null ? 0 : global.worldRenderers.length;
        if (visibility.length != sections) {
            visibility = new long[sections];
            seen = new int[sections];
            found = new int[sections];
            entered = new byte[sections];
            queue = new int[sections];
            visible = new WorldRenderer[sections];
        } else {
            Arrays.fill(visible, null);
        }
        Arrays.fill(visibility, Visibility.ALL);
        visibleCount = 0;
        active = false;
        flagsStale = true;
        dirty = true;
    }

    /** Something changed that the last walk didn't know: the walk is done again next frame. */
    public static void invalidate() {
        dirty = true;
    }

    /** {@code WorldRenderer.setPosition} to another place: it's empty and open until built. */
    public static void moved(WorldRenderer renderer) {
        if (renderer.chunkIndex < visibility.length) {
            visibility[renderer.chunkIndex] = Visibility.ALL;
        }
        dirty = true;
    }

    /** A section's build finished with this visibility. */
    public static void built(WorldRenderer renderer, long faces) {
        if (renderer.chunkIndex < visibility.length) {
            visibility[renderer.chunkIndex] = faces;
        }
        dirty = true;
    }

    /** Before the game's {@code WorldRenderer.updateRenderer} (on the main thread): the visibility from the world. */
    public static void beforeBuild(WorldRenderer renderer) {
        if (!renderer.needsUpdate || renderer.worldObj == null) {
            return;
        }
        Chunk chunk = renderer.worldObj.getChunkFromChunkCoords(renderer.posX >> 4, renderer.posZ >> 4);
        long[] opaque = new long[64];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    Block block = chunk.getBlock(x, renderer.posY + y, z);
                    if (block.isOpaqueCube()) {
                        int position = x | z << 4 | y << 8;
                        opaque[position >> 6] |= 1L << position;
                    }
                }
            }
        }
        built(renderer, Visibility.compute(opaque));
    }

    /** Whether the game reads occlusion query results (Advanced OpenGL): not while this culls. */
    public static boolean vanillaOcclusion(boolean enabled) {
        return enabled && !on();
    }

    /**
     * In place of {@code RenderGlobal.clipRenderersByFrustum}: finds the sections to draw. False lets the game test
     * its frustum instead (culling is off, or the camera isn't where the sections are).
     */
    public static boolean clip(RenderGlobal global, ICamera camera, float partialTicks) {
        WorldRenderer[] renderers = global.worldRenderers;
        if (!on() || renderers == null || renderers.length != seen.length) {
            stop();
            return false;
        }
        double x;
        double y;
        double z;
        ClippingHelper helper = null;
        if (camera instanceof Frustrum frustum) {
            x = frustum.xPosition;
            y = frustum.yPosition;
            z = frustum.zPosition;
            helper = frustum.clippingHelper;
        } else {
            EntityLivingBase view = Minecraft.getMinecraft().renderViewEntity;
            x = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
            y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks;
            z = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;
        }
        if (active && !dirty && helper != null && x == cameraX && y == cameraY && z == cameraZ && samePlanes(helper)
                && !FogOcclusion.changed()) {
            return true;
        }
        if (!walk(global, camera, helper, x, y, z)) {
            stop();
            return false;
        }
        active = true;
        dirty = false;
        cameraX = x;
        cameraY = y;
        cameraZ = z;
        if (helper != null) {
            for (int i = 0; i < 6; i++) {
                System.arraycopy(helper.frustum[i], 0, planes, i * 4, 4);
            }
        }
        return true;
    }

    /** Back to the game's frustum test, which sets every section's flag itself within a few frames. */
    private static void stop() {
        if (active) {
            active = false;
            flagsStale = true;
            dirty = true;
        }
    }

    private static boolean samePlanes(ClippingHelper helper) {
        for (int i = 0; i < 6; i++) {
            float[] plane = helper.frustum[i];
            for (int j = 0; j < 4; j++) {
                if (plane[j] != planes[i * 4 + j]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean walk(RenderGlobal global, ICamera camera, ClippingHelper helper, double x, double y, double z) {
        WorldRenderer[] renderers = global.worldRenderers;
        int wide = global.renderChunksWide;
        int tall = global.renderChunksTall;
        int deep = global.renderChunksDeep;
        if (flagsStale) {
            for (WorldRenderer renderer : renderers) {
                renderer.isInFrustum = false;
            }
            flagsStale = false;
        } else {
            for (int i = 0; i < visibleCount; i++) {
                visible[i].isInFrustum = false;
            }
        }
        visibleCount = 0;
        if (++walk == Integer.MAX_VALUE) {
            walk = 1;
            Arrays.fill(seen, 0);
            Arrays.fill(found, 0);
        }
        Culling.sections = renderers;
        sectionsWide = wide;
        sectionsTall = tall;
        sectionsDeep = deep;
        int startX = (int) Math.floor(x) >> 4;
        int startY = (int) Math.floor(y) >> 4;
        int startZ = (int) Math.floor(z) >> 4;
        boolean fog = FogOcclusion.begin(helper == null ? null : helper.frustum[5], x, y, z);
        int tail = 0;
        if (startY >= 0 && startY < tall) {
            int index = index(startX, startY, startZ, wide, tall, deep);
            if (!at(renderers[index], startX, startZ)) {
                return false;
            }
            seen[index] = walk;
            entered[index] = ALL_FACES;
            queue[tail++] = index;
        } else {
            // Above or below the world: from every section of the top or bottom layer in view, nearest first.
            boolean below = startY < 0;
            int layer = below ? 0 : tall - 1;
            long[] seeds = new long[wide * deep];
            int count = 0;
            for (int i = 0; i < wide * deep; i++) {
                int index = (i / wide * tall + layer) * wide + i % wide;
                WorldRenderer renderer = renderers[index];
                if (inFrustum(renderer, camera, helper, x, y, z)) {
                    long dx = (renderer.posX >> 4) - startX;
                    long dz = (renderer.posZ >> 4) - startZ;
                    seeds[count++] = (dx * dx + dz * dz) << 32 | index;
                }
            }
            Arrays.sort(seeds, 0, count);
            for (int i = 0; i < count; i++) {
                int index = (int) seeds[i];
                seen[index] = walk;
                entered[index] = (byte) (1 << (below ? DOWN : UP));
                queue[tail++] = index;
            }
        }
        int head = 0;
        while (head < tail) {
            int index = queue[head++];
            WorldRenderer renderer = renderers[index];
            // Wholly in the fog: not drawn, but the walk goes on through it (a section past it may be nearer along
            // the view direction).
            if (!fog || !FogOcclusion.fogged(renderer.posX, renderer.posY, renderer.posZ, renderer.posX + 16,
                    renderer.posY + 16, renderer.posZ + 16)) {
                renderer.isInFrustum = true;
                found[index] = walk;
                visible[visibleCount++] = renderer;
            }
            int sectionX = renderer.posX >> 4;
            int sectionY = renderer.posY >> 4;
            int sectionZ = renderer.posZ >> 4;
            int exits = exits(entered[index], visibility[renderer.chunkIndex]);
            // Only away from the camera, as a line of sight goes: never back towards it along an axis.
            exits &= ~(sectionY > startY ? 1 << DOWN : sectionY < startY ? 1 << UP : 0);
            exits &= ~(sectionZ > startZ ? 1 << NORTH : sectionZ < startZ ? 1 << SOUTH : 0);
            exits &= ~(sectionX > startX ? 1 << WEST : sectionX < startX ? 1 << EAST : 0);
            for (int face = 0; face < 6; face++) {
                if ((exits >> face & 1) == 0) {
                    continue;
                }
                int nextY = sectionY + DY[face];
                if (nextY < 0 || nextY >= tall) {
                    continue;
                }
                int nextX = sectionX + DX[face];
                int nextZ = sectionZ + DZ[face];
                int next = index(nextX, nextY, nextZ, wide, tall, deep);
                if (seen[next] == walk) {
                    // Reached again before it's been gone on from: through this face too. (Out of the frustum: 0.)
                    if (entered[next] != 0) {
                        entered[next] |= (byte) (1 << (face ^ 1));
                    }
                    continue;
                }
                WorldRenderer neighbour = renderers[next];
                // Past the edge of the render distance the index wraps to a section on the other side.
                if (!at(neighbour, nextX, nextZ)) {
                    continue;
                }
                seen[next] = walk;
                if (inFrustum(neighbour, camera, helper, x, y, z)) {
                    entered[next] = (byte) (1 << (face ^ 1));
                    queue[tail++] = next;
                } else {
                    entered[next] = 0;
                }
            }
        }
        return true;
    }

    /**
     * Whether a box in the world (an entity's, a block entity's) reaches into a section this frame's walk found: what
     * is only in sections the camera can't see into isn't drawn. True when the game's frustum test ran instead, for a
     * box taller or wider than a few sections (which are drawn either way, as the game's beacon beams), and above and
     * below the world for the top and bottom sections. Outside the render distance, false: as 1.8 does, entities
     * beyond the chunks drawn aren't drawn either.
     */
    public static boolean visible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (!active || !on()) {
            return true;
        }
        int x0 = (int) Math.floor(minX) >> 4;
        int x1 = (int) Math.floor(maxX) >> 4;
        int z0 = (int) Math.floor(minZ) >> 4;
        int z1 = (int) Math.floor(maxZ) >> 4;
        int top = sectionsTall - 1;
        int y0 = Math.clamp((int) Math.floor(minY) >> 4, 0, top);
        int y1 = Math.clamp((int) Math.floor(maxY) >> 4, 0, top);
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 27) {
            return true;
        }
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    int index = index(x, y, z, sectionsWide, sectionsTall, sectionsDeep);
                    if (found[index] == walk && at(sections[index], x, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The faces a section can be left by, given the faces it was entered by: every face for the camera's own section. */
    private static int exits(int entered, long visibility) {
        if (entered == ALL_FACES) {
            return ALL_FACES;
        }
        int exits = 0;
        for (int face = 0; face < 6; face++) {
            if ((entered >> face & 1) != 0) {
                exits |= (int) (visibility >>> (face * 6)) & ALL_FACES;
            }
        }
        return exits;
    }

    private static int index(int x, int y, int z, int wide, int tall, int deep) {
        return (Math.floorMod(z, deep) * tall + y) * wide + Math.floorMod(x, wide);
    }

    private static boolean at(WorldRenderer renderer, int sectionX, int sectionZ) {
        return renderer.posX == sectionX << 4 && renderer.posZ == sectionZ << 4;
    }

    /**
     * The game's test of the section's bounds against the frustum, with one corner per plane (the one furthest along
     * its normal) where the game tries all eight: the same answer, as a box is outside a plane only when that corner is.
     */
    private static boolean inFrustum(WorldRenderer renderer, ICamera camera, ClippingHelper helper, double x, double y, double z) {
        if (helper == null) {
            return camera.isBoundingBoxInFrustum(renderer.rendererBoundingBox);
        }
        double minX = renderer.posX - BOUNDS_MARGIN - x;
        double minY = renderer.posY - BOUNDS_MARGIN - y;
        double minZ = renderer.posZ - BOUNDS_MARGIN - z;
        double maxX = minX + 16 + 2 * BOUNDS_MARGIN;
        double maxY = minY + 16 + 2 * BOUNDS_MARGIN;
        double maxZ = minZ + 16 + 2 * BOUNDS_MARGIN;
        float[][] frustum = helper.frustum;
        for (int i = 0; i < 6; i++) {
            float[] plane = frustum[i];
            double distance = (double) plane[0] * (plane[0] > 0 ? maxX : minX) + (double) plane[1] * (plane[1] > 0 ? maxY : minY)
                    + (double) plane[2] * (plane[2] > 0 ? maxZ : minZ) + (double) plane[3];
            if (distance <= 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * In place of {@code RenderGlobal.renderSortedRenderers}: the found sections' display lists for this pass, near to
     * far (translucent: far to near), grouped by region into the game's render lists as it does. -1 when the game's
     * frustum test ran this frame, so the game draws.
     */
    @SuppressWarnings("unchecked") // RenderDistanceSorter is a raw Comparator
    public static int render(RenderGlobal global, int pass, double partialTicks) {
        if (!active) {
            return -1;
        }
        if (pass == 0) {
            int skipped = 0;
            int drawn = 0;
            for (int i = 0; i < visibleCount; i++) {
                if (visible[i].skipRenderPass[0]) {
                    skipped++;
                } else {
                    drawn++;
                }
            }
            global.renderersLoaded += global.worldRenderers.length;
            global.renderersBeingClipped += global.worldRenderers.length - visibleCount;
            global.renderersSkippingRenderPass += skipped;
            global.renderersBeingRendered += drawn;
        }
        EntityLivingBase view = Minecraft.getMinecraft().renderViewEntity;
        double x = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
        double y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks;
        double z = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;
        RenderList[] lists = global.allRenderLists;
        for (RenderList list : lists) {
            list.resetList();
        }
        int used = 0;
        int count = 0;
        for (int n = 0; n < visibleCount; n++) {
            WorldRenderer renderer = visible[pass == 0 ? n : visibleCount - 1 - n];
            int displayList = renderer.getGLCallListForPass(pass);
            if (displayList < 0) {
                continue;
            }
            int list = -1;
            for (int i = 0; i < used; i++) {
                if (lists[i].rendersChunk(renderer.posXMinus, renderer.posYMinus, renderer.posZMinus)) {
                    list = i;
                    break;
                }
            }
            if (list < 0) {
                list = used++;
                lists[list].setupRenderList(renderer.posXMinus, renderer.posYMinus, renderer.posZMinus, x, y, z);
            }
            lists[list].addGLRenderList(displayList);
            count++;
        }
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        Arrays.sort(lists, new RenderDistanceSorter(blockX - (blockX & 1023), blockZ - (blockZ & 1023)));
        global.renderAllRenderLists(pass, partialTicks);
        return count;
    }
}
