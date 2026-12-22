package dev.lich.ichor.v1_7_10.chunk;

import dev.lich.ichor.patch.DynamicLights;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * A chunk section and the two blocks around it, copied into flat arrays once on a builder thread ({@link #fill}), so
 * the block renderers' many reads of the same few blocks are array reads instead of {@code ChunkCache}'s (each a chunk
 * lookup, a storage lookup, nibble arrays and the block registry; a light lookup does that three times).
 * <p>
 * It is the section's {@code ChunkCache} too: it's made on the main thread as the game makes that (the constructor
 * reads the world's chunk map), and reads outside the copied blocks, or of a copy that couldn't be made (a missing
 * chunk), go to the chunks as before. Two blocks around the section, not one: the smooth lighting's corner checks of
 * the top and bottom faces read two blocks out, as do Leaves Smart's.
 * <p>
 * What it returns is what {@code ChunkCache} returns on a builder thread, including the mod's changes there: the biome
 * from the cache's own chunks ({@link ChunkBuilder#biome}) and Dynamic Lights in the packed light, with the light
 * sources as they were when the section was copied.
 */
public final class SectionCopy extends ChunkCache {
    /** Blocks along each axis: the section's 16 and two each side. */
    static final int SIZE = 20;
    private static final int MARGIN = 2;

    private final World world;
    private final int ox;
    private final int oy;
    private final int oz;
    /**
     * Copies' arrays given back by {@link #release}: a section's arrays are ~150 KB, and the main thread made a new
     * set for every section it queued (most of what it allocated while flying over new terrain).
     */
    private static final ConcurrentLinkedQueue<Storage> spare = new ConcurrentLinkedQueue<>();

    /** The arrays a copy is kept in, from {@link #spare} or new; every element is written before it's read. */
    private static final class Storage {
        final Block[] blocks = new Block[SIZE * SIZE * SIZE];
        final byte[] meta = new byte[SIZE * SIZE * SIZE];
        final byte[] sky = new byte[SIZE * SIZE * SIZE];
        final byte[] light = new byte[SIZE * SIZE * SIZE];
        final float[] ao = new float[SIZE * SIZE * SIZE];
        final int[] flags = new int[SIZE * SIZE * SIZE];
        final int[] mixed = new int[SIZE * SIZE * SIZE];
        final BiomeGenBase[] biomes = new BiomeGenBase[SIZE * SIZE];
    }

    /** This copy's {@link Storage} while it has them ({@link #copied}). */
    private Storage arrays;
    private Block[] blocks;
    private byte[] meta;
    private byte[] sky;
    private byte[] light;
    /** Per block: {@code getAmbientOcclusionLightValue}, and its {@link BlockInfo} flags. */
    private float[] ao;
    private int[] flags;
    /** The builder thread's answers, for blocks outside the copy or a copy that wasn't made. */
    private BlockInfo info;
    /** Dynamic Lights' block light in sixteenths, or null without any source near enough. */
    private short[] dynamic;
    /** {@code Block.getMixedBrightnessForBlock} per block, worked out when first asked for; -1 until then. */
    private int[] mixed;
    private BiomeGenBase[] biomes;
    private boolean copied;

    /** The cache for the section at x, y, z, as {@code WorldRenderer.updateRenderer} makes it. Main thread. */
    public SectionCopy(World world, int x, int y, int z) {
        super(world, x - 1, y - 1, z - 1, x + 17, y + 17, z + 17, 1);
        this.world = world;
        this.ox = x - MARGIN;
        this.oy = y - MARGIN;
        this.oz = z - MARGIN;
    }

    /** Copies the blocks. On the builder thread, before anything reads them; {@code info} is the thread's. */
    void fill(BlockInfo info) {
        this.info = info;
        for (int cx = ox >> 4; cx <= (ox + SIZE - 1) >> 4; cx++) {
            for (int cz = oz >> 4; cz <= (oz + SIZE - 1) >> 4; cz++) {
                int ix = cx - chunkX;
                int iz = cz - chunkZ;
                if (ix < 0 || iz < 0 || ix >= chunkArray.length || iz >= chunkArray[ix].length || chunkArray[ix][iz] == null) {
                    return;
                }
            }
        }
        Storage taken = spare.poll();
        arrays = taken != null ? taken : new Storage();
        blocks = arrays.blocks;
        meta = arrays.meta;
        sky = arrays.sky;
        light = arrays.light;
        ao = arrays.ao;
        flags = arrays.flags;
        mixed = arrays.mixed;
        biomes = arrays.biomes;
        boolean noSky = world.provider.hasNoSky;
        int airFlags = info.flags(0);
        float airAo = info.ao(0);
        int i = 0;
        for (int y = oy; y < oy + SIZE; y++) {
            if (y < 0 || y > 255) {
                // Outside the world: ChunkCache reads air, and the light at the nearest height in the world.
                for (int z = oz; z < oz + SIZE; z++) {
                    for (int x = ox; x < ox + SIZE; x++, i++) {
                        copySlowly(i, x, y, z);
                    }
                }
                continue;
            }
            int ly = y & 15;
            for (int z = oz; z < oz + SIZE; z++) {
                int lz = z & 15;
                // The row's part in each chunk it crosses, from that chunk's storage arrays, read as
                // ExtendedBlockStorage's getters read them.
                for (int x = ox, end; x < ox + SIZE; x = end) {
                    end = Math.min(ox + SIZE, (x | 15) + 1);
                    Chunk chunk = chunkArray[(x >> 4) - chunkX][(z >> 4) - chunkZ];
                    ExtendedBlockStorage storage = chunk.getBlockStorageArray()[y >> 4];
                    if (storage == null) {
                        // Chunk.getSavedLightValue of a missing storage: daylight above the height map, else dark.
                        for (int at = x; at < end; at++, i++) {
                            blocks[i] = Blocks.air;
                            flags[i] = airFlags;
                            ao[i] = airAo;
                            meta[i] = 0;
                            sky[i] = (byte) (noSky ? 0 : chunk.canBlockSeeTheSky(at & 15, y, lz) ? EnumSkyBlock.Sky.defaultLightValue : 0);
                            light[i] = 0;
                        }
                        continue;
                    }
                    byte[] lsb = storage.getBlockLSBArray();
                    NibbleArray msbArray = storage.getBlockMSBArray();
                    byte[] msb = msbArray == null ? null : msbArray.data;
                    byte[] metadata = storage.getMetadataArray().data;
                    byte[] blockLight = storage.getBlocklightArray().data;
                    NibbleArray skyArray = noSky ? null : storage.getSkylightArray();
                    byte[] skyLight = skyArray == null ? null : skyArray.data;
                    for (int at = x; at < end; at++, i++) {
                        int index = ly << 8 | lz << 4 | (at & 15);
                        int id = lsb[index] & 255;
                        if (msb != null) {
                            id |= nibble(msb, index) << 8;
                        }
                        int blockFlags = info.flags(id);
                        blocks[i] = info.block(id);
                        flags[i] = blockFlags;
                        ao[i] = info.ao(id);
                        meta[i] = (byte) nibble(metadata, index);
                        if ((blockFlags & BlockInfo.NEIGHBOR_LIGHT) != 0) {
                            // Slabs, stairs, farmland: the brightest of the neighbours' light.
                            sky[i] = (byte) getSkyBlockTypeBrightness(EnumSkyBlock.Sky, at, y, z);
                            light[i] = (byte) getSkyBlockTypeBrightness(EnumSkyBlock.Block, at, y, z);
                        } else {
                            sky[i] = (byte) (skyLight == null ? 0 : nibble(skyLight, index));
                            light[i] = (byte) nibble(blockLight, index);
                        }
                    }
                }
            }
        }
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                biomes[z * SIZE + x] = ChunkBuilder.biome(chunkArray, chunkX, chunkZ, ox + x, oz + z);
            }
        }
        if (world.isRemote && DynamicLights.active()) {
            short[] lights = new short[blocks.length];
            boolean any = false;
            i = 0;
            for (int y = oy; y < oy + SIZE; y++) {
                for (int z = oz; z < oz + SIZE; z++) {
                    for (int x = ox; x < ox + SIZE; x++, i++) {
                        lights[i] = (short) DynamicLights.light(0, x, y, z);
                        any |= lights[i] != 0;
                    }
                }
            }
            dynamic = any ? lights : null;
        }
        Arrays.fill(mixed, -1);
        copied = true;
    }

    /**
     * Gives the arrays back for another section's copy, once nothing reads this one any more (the builder thread is
     * done with it and left no block for the main thread to draw). Reads after this go to the chunks, as without a
     * copy.
     */
    void release() {
        if (!copied) {
            return;
        }
        copied = false;
        Storage given = arrays;
        arrays = null;
        blocks = null;
        meta = null;
        sky = null;
        light = null;
        ao = null;
        flags = null;
        mixed = null;
        biomes = null;
        dynamic = null;
        spare.add(given);
    }

    /**
     * What differs between the copy and the chunks now, around the section (one block out, what the game's renderers
     * read): for {@code ichor.debug.checkMesher}, just after {@link #fill}, on the same thread. Blocks the main
     * thread changed or relit since the copy count too. Null when nothing differs.
     */
    String differences() {
        if (!copied) {
            return null;
        }
        int blockDifferences = 0;
        int lightDifferences = 0;
        for (int y = oy + 1; y < oy + SIZE - 1; y++) {
            for (int z = oz + 1; z < oz + SIZE - 1; z++) {
                for (int x = ox + 1; x < ox + SIZE - 1; x++) {
                    Block block = super.getBlock(x, y, z);
                    if (getBlock(x, y, z) != block || block != Blocks.air && getBlockMetadata(x, y, z) != super.getBlockMetadata(x, y, z)) {
                        blockDifferences++;
                    } else if (getLightBrightnessForSkyBlocks(x, y, z, 0) != super.getLightBrightnessForSkyBlocks(x, y, z, 0)
                            || getLightBrightnessForSkyBlocks(x, y, z, 15) != super.getLightBrightnessForSkyBlocks(x, y, z, 15)) {
                        lightDifferences++;
                    }
                }
            }
        }
        return blockDifferences + lightDifferences == 0 ? null : blockDifferences + " blocks and " + lightDifferences + " lights";
    }

    /** {@code NibbleArray.get} of a chunk storage's 4096 nibbles, at the index y << 8 | z << 4 | x. */
    private static int nibble(byte[] data, int index) {
        return (index & 1) == 0 ? data[index >> 1] & 15 : data[index >> 1] >> 4 & 15;
    }

    /** Copies the block at x, y, z through ChunkCache's own methods. */
    private void copySlowly(int i, int x, int y, int z) {
        Block block = super.getBlock(x, y, z);
        int id = BlockInfo.id(block);
        blocks[i] = block;
        flags[i] = info.flags(id);
        ao[i] = info.ao(id);
        meta[i] = block == Blocks.air ? 0 : (byte) super.getBlockMetadata(x, y, z);
        sky[i] = (byte) getSkyBlockTypeBrightness(EnumSkyBlock.Sky, x, y, z);
        light[i] = (byte) getSkyBlockTypeBrightness(EnumSkyBlock.Block, x, y, z);
    }

    /** The index of x, y, z in the arrays, or -1 outside the copy. */
    private int index(int x, int y, int z) {
        int dx = x - ox;
        int dy = y - oy;
        int dz = z - oz;
        if (!copied || (dx | dy | dz) < 0 || dx >= SIZE || dy >= SIZE || dz >= SIZE) {
            return -1;
        }
        return (dy * SIZE + dz) * SIZE + dx;
    }

    /** The block at x, y, z, which must be in the copy: for the mesher, which reads two blocks out at most. */
    Block block(int x, int y, int z) {
        return blocks[((y - oy) * SIZE + z - oz) * SIZE + x - ox];
    }

    /** {@code getAmbientOcclusionLightValue} of the block at x, y, z, which must be in the copy. */
    float ao(int x, int y, int z) {
        return ao[((y - oy) * SIZE + z - oz) * SIZE + x - ox];
    }

    /** {@code isOpaqueCube} of the block at x, y, z, which must be in the copy. */
    boolean opaque(int x, int y, int z) {
        return (flags[((y - oy) * SIZE + z - oz) * SIZE + x - ox] & BlockInfo.OPAQUE) != 0;
    }

    /** {@code getCanBlockGrass} of the block at x, y, z, which must be in the copy. */
    boolean blocksGrass(int x, int y, int z) {
        return (flags[((y - oy) * SIZE + z - oz) * SIZE + x - ox] & BlockInfo.BLOCKS_GRASS) != 0;
    }

    /** The {@link BlockInfo} flags of {@code block}, the block at x, y, z; with or without a copy. */
    int flags(Block block, int x, int y, int z) {
        int i = index(x, y, z);
        return i < 0 ? info.flags(BlockInfo.id(block)) : flags[i];
    }

    /** {@code Block.getMixedBrightnessForBlock} at x, y, z, which must be in the copy, of a block that doesn't change it. */
    int mixed(int x, int y, int z) {
        int i = ((y - oy) * SIZE + z - oz) * SIZE + x - ox;
        int value = mixed[i];
        if (value < 0) {
            // Block's own method, through this copy: the light of the block there (Forge asks the block's position-
            // dependent light value) and its quirk for slabs.
            value = Blocks.stone.getMixedBrightnessForBlock(this, x, y, z);
            mixed[i] = value;
        }
        return value;
    }

    /** Whether the copy was made: without it, the mesher isn't used. */
    boolean copied() {
        return copied;
    }

    /**
     * On a builder thread, only a tile entity the chunk has: {@code Chunk.func_150806_e} would make and add a missing
     * one to the world, which only the main thread may do. Mods' renderers on the workers ({@link ModRenderers}) may ask.
     */
    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        if (!Tessellators.onWorker()) {
            return super.getTileEntity(x, y, z);
        }
        int ix = (x >> 4) - chunkX;
        int iz = (z >> 4) - chunkZ;
        if (y < 0 || y >= 256 || ix < 0 || iz < 0 || ix >= chunkArray.length || iz >= chunkArray[ix].length || chunkArray[ix][iz] == null) {
            return null;
        }
        try {
            TileEntity tile = (TileEntity) chunkArray[ix][iz].chunkTileEntityMap.get(new ChunkPosition(x & 15, y, z & 15));
            return tile == null || tile.isInvalid() ? null : tile;
        } catch (RuntimeException e) {
            // The main thread changed the map meanwhile.
            return null;
        }
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        int i = index(x, y, z);
        return i < 0 ? super.getBlock(x, y, z) : blocks[i];
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        int i = index(x, y, z);
        return i < 0 ? super.getBlockMetadata(x, y, z) : meta[i];
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minBlockLight) {
        int i = index(x, y, z);
        if (i < 0) {
            return super.getLightBrightnessForSkyBlocks(x, y, z, minBlockLight);
        }
        int block = Math.max(light[i], minBlockLight);
        int packed = sky[i] << 20 | block << 4;
        // DynamicLights.light, from the sources as they were when copied.
        if (dynamic != null && dynamic[i] > (packed & 0xFFFF)) {
            packed = packed & 0xFFFF0000 | dynamic[i];
        }
        return packed;
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        int dx = x - ox;
        int dz = z - oz;
        if (!copied || (dx | dz) < 0 || dx >= SIZE || dz >= SIZE) {
            return super.getBiomeGenForCoords(x, z);
        }
        return biomes[dz * SIZE + dx];
    }
}
