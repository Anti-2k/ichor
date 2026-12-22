package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.EntityCulling;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/**
 * The world's solid blocks for {@link EntityCulling}'s thread: the chunks around the camera, taken on the render
 * thread (the client's chunk map isn't safe to read from another), their blocks read by the thread as the chunk
 * builders read them. A block changing meanwhile only makes an answer a round late.
 */
final class Occluders implements EntityCulling.Voxels {
    private final Chunk[] chunks;
    private final int minX;
    private final int minZ;
    private final int size;

    private Occluders(Chunk[] chunks, int minX, int minZ, int size) {
        this.chunks = chunks;
        this.minX = minX;
        this.minZ = minZ;
        this.size = size;
    }

    /** The chunks within {@code radius} chunks of the camera's chunk. Render thread. */
    static Occluders around(World world, int chunkX, int chunkZ, int radius) {
        int size = 2 * radius + 1;
        Chunk[] chunks = new Chunk[size * size];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int cx = chunkX - radius + x;
                int cz = chunkZ - radius + z;
                if (world.getChunkProvider().chunkExists(cx, cz)) {
                    chunks[z * size + x] = world.getChunkFromChunkCoords(cx, cz);
                }
            }
        }
        return new Occluders(chunks, chunkX - radius, chunkZ - radius, size);
    }

    @Override
    public boolean opaque(int x, int y, int z) {
        if (y < 0 || y > 255) {
            return false;
        }
        int cx = (x >> 4) - minX;
        int cz = (z >> 4) - minZ;
        if (cx < 0 || cz < 0 || cx >= size || cz >= size) {
            return false;
        }
        Chunk chunk = chunks[cz * size + cx];
        if (chunk == null) {
            return false;
        }
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[y >> 4];
        return storage != null && storage.getBlockByExtId(x & 15, y & 15, z & 15).isOpaqueCube();
    }
}
