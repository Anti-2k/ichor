package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.FogOcclusion;
import dev.lich.ichor.v1_8_9.mixin.RenderInfoAccessor;
import net.minecraft.client.renderer.ViewFrustum;
import net.minecraft.client.renderer.chunk.CompiledChunk;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The chunk sections {@code RenderGlobal}'s loops over the sections drawn ({@code renderInfos}) have work in. Each
 * frame the game walks every section drawn once per block layer (four times) to find the ones with blocks of the
 * layer, once to find entities (a chunk lookup in a hash map and a look at the section's entity list, per section)
 * and once more for block entities: with a thousand or more sections drawn, these walks took about a third of the
 * render thread. Here each loop is handed only the sections it has work in, in the game's order, so its own code
 * runs as before on fewer sections. The lists of sections with a layer's blocks and with block entities are worked
 * out again only when the sections drawn change ({@code setupTerrain} makes a new list then) or a section's build
 * changes; the sections with entities from the world's entities each time (their sections, looked up in the
 * frustum's grid). Sections wholly in the fog are in none of the lists ({@link FogOcclusion}).
 */
public final class Sections {
    private static final EnumWorldBlockLayer[] LAYERS = EnumWorldBlockLayer.values();
    private static final List<ArrayList<Object>> withLayer = new ArrayList<>();
    private static final ArrayList<Object> withBlockEntities = new ArrayList<>();
    private static final ArrayList<Object> withEntities = new ArrayList<>();

    static {
        for (int i = 0; i < LAYERS.length; i++) {
            withLayer.add(new ArrayList<>());
        }
    }

    /** The list the others were worked out from, and its size then. */
    private static List<?> source;
    private static int sourceSize = -1;
    private static ViewFrustum sourceFrustum;
    /** A section's build (or its being cleared) since: set by the threads that finish builds. */
    private static volatile boolean builtSince = true;

    /** Per grid cell of the frustum ({@code ViewFrustum.renderChunks}' index): the section's place in the list. */
    private static int[] order = new int[0];
    /** Per grid cell: the update its {@link #order} and {@link #positions} are from (else it isn't drawn). */
    private static int[] orderUpdate = new int[0];
    private static long[] positions = new long[0];
    private static int update;
    /** Per grid cell: the last time its section was picked for entities. */
    private static int[] picked = new int[0];
    private static int pick;
    private static int[] pickedOrder = new int[64];

    private Sections() {
    }

    /** {@code RenderChunk.setCompiledChunk} or {@code stopCompileTask}: a section's layers or block entities changed. */
    public static void built() {
        builtSince = true;
        walkBuilt.set(true);
    }

    /** A section's build changed since {@link #walkNeeded} last looked (set by the threads that finish builds). */
    private static final AtomicBoolean walkBuilt = new AtomicBoolean(true);
    /** The frustum's matrix at the last {@link #walkNeeded}. */
    private static final float[] walkClipping = new float[16];

    /**
     * Whether {@code setupTerrain} must walk the sections again for a reason besides those it checks itself (the
     * camera's position and rotation, its own dirty flag): a section's build changed, which changes which of its faces
     * see each other, or the frustum did (the field of view, the third person camera, view bobbing). The game walks
     * again on every frame while any section waits for a build, and marks its walk dirty for every section drawn that
     * needs one; neither changes what the walk finds, but with a build or two pending at any time (the usual case) the
     * walk, its garbage and the flood fill of the camera's section ran on nearly every frame: about a tenth of the
     * render thread with the camera standing still. The queueing of builds after the walk still runs every frame.
     */
    public static boolean walkNeeded(ICamera camera) {
        boolean needed = walkBuilt.getAndSet(false) || FogOcclusion.changed();
        if (camera instanceof Frustum frustum) {
            float[] clipping = frustum.clippingHelper.clippingMatrix;
            if (!Arrays.equals(clipping, walkClipping)) {
                System.arraycopy(clipping, 0, walkClipping, 0, 16);
                needed = true;
            }
            System.arraycopy(frustum.clippingHelper.frustum[5], 0, nearPlane, 0, 4);
            cameraX = frustum.xPosition;
            cameraY = frustum.yPosition;
            cameraZ = frustum.zPosition;
            cameraKnown = true;
        } else {
            needed = true;
            cameraKnown = false;
        }
        return needed;
    }

    /** The frustum's near plane and position at the last {@link #walkNeeded}, for {@link FogOcclusion}. */
    private static final float[] nearPlane = new float[4];
    private static double cameraX;
    private static double cameraY;
    private static double cameraZ;
    private static boolean cameraKnown;

    /** The list {@code renderBlockLayer} has read in this call, and whether the layer lists were worked out from it. */
    private static List<?> pinned;
    private static boolean pinnedLists;

    /**
     * At the start of {@code renderBlockLayer}, which reads the list several times (its loop's bounds, then each
     * section): the lists are worked out again only at its first read, not when a build finishes in the middle of its
     * loop (the list would change size under it).
     */
    public static void layerStarted() {
        pinned = null;
    }

    /** The sections drawn that have blocks of {@code layer}, for {@code renderBlockLayer}'s loops. */
    public static List<?> withLayer(List<?> infos, ViewFrustum frustum, EnumWorldBlockLayer layer) {
        if (pinned != infos) {
            pinned = infos;
            pinnedLists = update(infos, frustum);
        }
        return pinnedLists ? withLayer.get(layer.ordinal()) : infos;
    }

    /** The sections drawn that have block entities. */
    public static List<?> withBlockEntities(List<?> infos, ViewFrustum frustum) {
        return update(infos, frustum) ? withBlockEntities : infos;
    }

    /** The sections drawn that the world's entities are in, in the order the game draws the sections. */
    public static List<?> withEntities(List<?> infos, ViewFrustum frustum, World world) {
        if (world == null || !update(infos, frustum)) {
            return infos;
        }
        if (++pick == Integer.MAX_VALUE) {
            pick = 1;
            Arrays.fill(picked, 0);
        }
        int count = 0;
        List<Entity> entities = world.loadedEntityList;
        for (int i = 0, size = entities.size(); i < size; i++) {
            Entity entity = entities.get(i);
            if (!entity.addedToChunk) {
                continue;
            }
            // The chunk keeps the entity in the list of the section chunkCoordY says, clamped to the chunk's height.
            int x = entity.chunkCoordX;
            int y = Math.clamp(entity.chunkCoordY, 0, 15);
            int z = entity.chunkCoordZ;
            int index = index(frustum, x, y, z);
            if (index < 0 || orderUpdate[index] != update || picked[index] == pick || positions[index] != pack(x, y, z)) {
                continue;
            }
            picked[index] = pick;
            if (count == pickedOrder.length) {
                pickedOrder = Arrays.copyOf(pickedOrder, count * 2);
            }
            pickedOrder[count++] = order[index];
        }
        Arrays.sort(pickedOrder, 0, count);
        withEntities.clear();
        for (int i = 0; i < count; i++) {
            withEntities.add(infos.get(pickedOrder[i]));
        }
        return withEntities;
    }

    /**
     * Whether a box in the world reaches into a section drawn, as the lists were last worked out (this frame, by the
     * time particles are drawn); true before there are any, and for a box wider than a few sections.
     */
    public static boolean visible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        ViewFrustum frustum = sourceFrustum;
        if (frustum == null || source == null) {
            return true;
        }
        int x0 = (int) Math.floor(minX) >> 4;
        int x1 = (int) Math.floor(maxX) >> 4;
        int z0 = (int) Math.floor(minZ) >> 4;
        int z1 = (int) Math.floor(maxZ) >> 4;
        int top = frustum.countChunksY - 1;
        int y0 = Math.clamp((int) Math.floor(minY) >> 4, 0, top);
        int y1 = Math.clamp((int) Math.floor(maxY) >> 4, 0, top);
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 27) {
            return true;
        }
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    int index = index(frustum, x, y, z);
                    if (index >= 0 && orderUpdate[index] == update && positions[index] == pack(x, y, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Works the lists out again if the sections drawn or their builds changed; false if there's no frustum yet. */
    private static boolean update(List<?> infos, ViewFrustum frustum) {
        if (frustum == null || frustum.renderChunks == null) {
            return false;
        }
        if (infos == source && infos.size() == sourceSize && frustum == sourceFrustum && !builtSince) {
            return true;
        }
        builtSince = false;
        source = infos;
        sourceSize = infos.size();
        sourceFrustum = frustum;
        int cells = frustum.renderChunks.length;
        if (order.length != cells) {
            order = new int[cells];
            orderUpdate = new int[cells];
            positions = new long[cells];
            picked = new int[cells];
            update = 0;
        }
        if (++update == Integer.MAX_VALUE) {
            update = 1;
            Arrays.fill(orderUpdate, 0);
        }
        for (ArrayList<Object> list : withLayer) {
            list.clear();
        }
        withBlockEntities.clear();
        boolean fog = FogOcclusion.begin(cameraKnown ? nearPlane : null, cameraX, cameraY, cameraZ);
        for (int i = 0; i < sourceSize; i++) {
            Object info = infos.get(i);
            RenderChunk section = ((RenderInfoAccessor) info).ichor$renderChunk();
            BlockPos position = section.getPosition();
            if (fog && FogOcclusion.fogged(position.getX(), position.getY(), position.getZ(), position.getX() + 16,
                    position.getY() + 16, position.getZ() + 16)) {
                // Wholly in the fog: in none of the lists, so neither its blocks nor what's in it are drawn.
                continue;
            }
            int x = position.getX() >> 4;
            int y = position.getY() >> 4;
            int z = position.getZ() >> 4;
            int index = index(frustum, x, y, z);
            if (index >= 0) {
                order[index] = i;
                orderUpdate[index] = update;
                positions[index] = pack(x, y, z);
            }
            CompiledChunk compiled = section.getCompiledChunk();
            for (int layer = 0; layer < LAYERS.length; layer++) {
                if (!compiled.isLayerEmpty(LAYERS[layer])) {
                    withLayer.get(layer).add(info);
                }
            }
            if (!compiled.getTileEntities().isEmpty()) {
                withBlockEntities.add(info);
            }
        }
        return true;
    }

    /** {@code ViewFrustum.getRenderChunk}'s grid cell for a section, or -1 above or below the world. */
    private static int index(ViewFrustum frustum, int x, int y, int z) {
        if (y < 0 || y >= frustum.countChunksY) {
            return -1;
        }
        return (Math.floorMod(z, frustum.countChunksZ) * frustum.countChunksY + y) * frustum.countChunksX
                + Math.floorMod(x, frustum.countChunksX);
    }

    private static long pack(int x, int y, int z) {
        return (long) x << 36 ^ (long) (z & 0xFFFFFFF) << 8 ^ y;
    }
}
