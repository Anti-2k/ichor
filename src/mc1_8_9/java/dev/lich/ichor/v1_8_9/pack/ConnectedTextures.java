package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.Ctm;
import dev.lich.ichor.pack.CtmDefaults;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.block.Block;
import net.minecraft.block.BlockGlass;
import net.minecraft.block.BlockPane;
import net.minecraft.block.BlockQuartz;
import net.minecraft.block.BlockRotatedPillar;
import net.minecraft.block.BlockStainedGlass;
import net.minecraft.block.BlockStainedGlassPane;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.IWorldNameable;
import net.minecraft.world.biome.BiomeGenBase;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringTokenizer;

/**
 * 1.8.9's connected textures ({@link Ctm}, as OptiFine on 1.8.9 has them). The rules are read and their tiles
 * registered in the block atlas just before it's stitched ({@code TextureMapMixin}). Where
 * {@code BlockRendererDispatcher.renderBlock} has looked up a block's model ({@code BlockRendererDispatcherMixin}), the
 * model is wrapped in one whose quads, as the renderer asks for those of a side, come out with the rule's tile (the
 * same part of it as of the quad's own sprite) or, for {@code ctm_compact}, split into pieces of tiles; so the game's
 * renderer, Forge's and the mod's mesher all draw them. Glass panes lose the caps OptiFine hides between stacked panes.
 * Overlay rules add quads of their tiles, which {@link Overlays} draws after the block.
 *
 * <p>The game's quads don't know their sprite: it is found from their texture coordinates ({@link #sprite}).
 */
public final class ConnectedTextures {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final boolean FORGE = ConnectedTextures.class.getClassLoader().getResource("net/minecraftforge/common/MinecraftForge.class") != null;
    private static volatile Ctm ctm;
    /** The sprites added to the block atlas for the rules, removed again before the next reload adds its own. */
    private static final Set<String> added = new HashSet<>();
    /** The packs of the last load, for {@link #location}: a pack's own tile wins over a built-in one's vanilla texture. */
    private static volatile PackFiles packFiles;
    /** The block atlas's sprites by a grid over its texture coordinates (cells of {@link #grid} per side). */
    private static volatile TextureAtlasSprite[] cells;
    private static volatile TextureAtlasSprite[] all = new TextureAtlasSprite[0];
    private static int grid;
    private static final ThreadLocal<Ctm.Result> RESULTS = ThreadLocal.withInitial(Ctm.Result::new);
    private static final ThreadLocal<View> VIEWS = ThreadLocal.withInitial(View::new);

    private ConnectedTextures() {
    }

    /**
     * Before the block atlas is stitched: the rules of the packs now on, their tiles added to {@code sprites} (the
     * atlas's registered sprites by name).
     */
    public static void load(Map<String, TextureAtlasSprite> sprites, IResourceManager resources) {
        for (String name : added) {
            sprites.remove(name);
        }
        added.clear();
        Ctm.Host host = new Ctm.Host() {
            @Override
            public boolean rules189() {
                return true;
            }

            @Override
            public InputStream open(String path) throws IOException {
                try {
                    return resources.getResource(new ResourceLocation(path)).getInputStream();
                } catch (IOException e) {
                    return null;
                }
            }

            @Override
            public Ctm.MatchBlock[] parseBlocks(String value) {
                return blocks(value);
            }

            @Override
            public Object registerTile(String name) {
                return register(sprites, name);
            }

            @Override
            public Object registerMatchTile(String name) {
                return register(sprites, name);
            }

            @Override
            public Object existingSprite(String name) {
                TextureAtlasSprite sprite = sprites.get(new ResourceLocation(name).toString());
                return sprite != null ? sprite : sprites.get(new ResourceLocation("blocks/" + name).toString());
            }

            @Override
            public Object tintState(String value) {
                Ctm.MatchBlock[] blocks = blocks(value);
                return blocks == null || blocks.length != 1 ? null : Block.getBlockById(blocks[0].id()).getDefaultState();
            }
        };
        PackFiles files = Packs.files();
        packFiles = files;
        Ctm loaded = Ctm.load(files, host, CtmDefaults.rules(files));
        Overlays.reloaded();
        ctm = loaded.size() > 0 ? loaded : null;
        if (loaded.size() > 0) {
            LOG.info("Ichor: {} connected texture rules, {} tiles", loaded.size(), added.size());
        }
    }

    /** A tile's sprite: a name without a folder is a block texture, {@code textures/} is left off. */
    private static TextureAtlasSprite register(Map<String, TextureAtlasSprite> sprites, String name) {
        ResourceLocation location = new ResourceLocation(name);
        String path = location.getResourcePath();
        if (path.indexOf('/') < 0) {
            path = "blocks/" + path;
        } else if (path.startsWith("textures/")) {
            path = path.substring("textures/".length());
        }
        String key = new ResourceLocation(location.getResourceDomain(), path).toString();
        TextureAtlasSprite sprite = sprites.get(key);
        if (sprite == null) {
            sprite = new PackSprite(key);
            sprites.put(key, sprite);
            added.add(key);
        }
        return sprite;
    }

    /** After the block atlas is stitched: the grid that finds a quad's sprite by its texture coordinates. */
    public static void stitched(Collection<TextureAtlasSprite> sprites) {
        TextureAtlasSprite[] list = sprites.toArray(new TextureAtlasSprite[0]);
        // Each cell holds the sprite its centre is in. Cells at most half the smallest sprite a side (at most 1024 a
        // side), so a point in a sprite is either in a cell of that sprite or next to one (sprite looks at those).
        float smallest = 1;
        for (TextureAtlasSprite sprite : list) {
            smallest = Math.min(smallest, Math.min(sprite.getMaxU() - sprite.getMinU(), sprite.getMaxV() - sprite.getMinV()));
        }
        int size = Math.max(1, Math.min(1024, 2 * (int) Math.ceil(1 / Math.max(smallest, 1e-6f))));
        TextureAtlasSprite[] grid = new TextureAtlasSprite[size * size];
        for (TextureAtlasSprite sprite : list) {
            int u0 = Math.max(0, (int) Math.ceil(sprite.getMinU() * size - 0.5F));
            int u1 = Math.min(size - 1, (int) Math.floor(sprite.getMaxU() * size - 0.5F));
            int v0 = Math.max(0, (int) Math.ceil(sprite.getMinV() * size - 0.5F));
            int v1 = Math.min(size - 1, (int) Math.floor(sprite.getMaxV() * size - 0.5F));
            for (int v = v0; v <= v1; v++) {
                for (int u = u0; u <= u1; u++) {
                    grid[v * size + u] = sprite;
                }
            }
        }
        ConnectedTextures.grid = size;
        all = list;
        cells = grid;
    }

    /** The sprite of the block atlas a quad shows: the one its texture coordinates' centre is in, or null. */
    static TextureAtlasSprite sprite(BakedQuad quad) {
        TextureAtlasSprite[] grid = cells;
        if (grid == null) {
            return null;
        }
        int[] data = quad.getVertexData();
        int stride = data.length / 4;
        float u = 0;
        float v = 0;
        for (int i = 0; i < 4; i++) {
            u += Float.intBitsToFloat(data[i * stride + 4]);
            v += Float.intBitsToFloat(data[i * stride + 5]);
        }
        u /= 4;
        v /= 4;
        int size = ConnectedTextures.grid;
        int cu = (int) (u * size);
        int cv = (int) (v * size);
        for (int dv = 0; dv <= 2; dv++) {
            // The cell itself first, then its neighbours.
            int gv = cv + (dv == 2 ? -1 : dv);
            if (gv < 0 || gv >= size) {
                continue;
            }
            for (int du = 0; du <= 2; du++) {
                int gu = cu + (du == 2 ? -1 : du);
                if (gu < 0 || gu >= size) {
                    continue;
                }
                TextureAtlasSprite sprite = grid[gv * size + gu];
                if (sprite != null && inside(sprite, u, v)) {
                    return sprite;
                }
            }
        }
        // Only where the grid is coarser than half the smallest sprite, or the point is in no sprite.
        for (TextureAtlasSprite sprite : all) {
            if (inside(sprite, u, v)) {
                return sprite;
            }
        }
        return null;
    }

    private static boolean inside(TextureAtlasSprite sprite, float u, float v) {
        return u >= sprite.getMinU() && u <= sprite.getMaxU() && v >= sprite.getMinV() && v <= sprite.getMaxV();
    }

    /** matchBlocks on 1.8.9: names (with a namespace) or ids, each with a metadata list or block state properties. */
    static Ctm.MatchBlock[] blocks(String value) {
        return blocks(value, false);
    }

    /** {@link #blocks(String)}; with {@code halves} {@code half=upper} finds a double plant's top. */
    public static Ctm.MatchBlock[] blocks(String value, boolean halves) {
        List<Ctm.MatchBlock> blocks = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ");
        while (tokens.hasMoreTokens()) {
            String[] parts = tokens.nextToken().trim().split(":", -1);
            String domain = "minecraft";
            int first = 0;
            if (parts.length >= 2 && !parts[1].isEmpty() && !Character.isDigit(parts[1].charAt(0)) && !parts[1].contains("=")) {
                domain = parts[0];
                first = 1;
            }
            String name = parts[first];
            List<Block> named = new ArrayList<>();
            if (!name.isEmpty() && Character.isDigit(name.charAt(0))) {
                int[] ids = Ctm.intList(name, ",");
                boolean ok = ids.length > 0;
                for (int id : ids) {
                    Block block = Block.getBlockById(id);
                    if (block == null || block == Blocks.air && id != 0) {
                        ok = false;
                        break;
                    }
                    named.add(block);
                }
                if (!ok) {
                    continue;
                }
            } else {
                Block block = Block.blockRegistry.getObject(new ResourceLocation(domain, name));
                if (block == null || block == Blocks.air && !name.equals("air")) {
                    continue;
                }
                named.add(block);
            }
            String[] parameters = java.util.Arrays.copyOfRange(parts, first + 1, parts.length);
            for (Block block : named) {
                int metas = metas(block, parameters, halves);
                if (metas == 0) {
                    continue;
                }
                blocks.add(new Ctm.MatchBlock(Block.getIdFromBlock(block), metas == 0xFFFF ? -1 : metas));
            }
        }
        return blocks.isEmpty() ? null : blocks.toArray(new Ctm.MatchBlock[0]);
    }

    /** The metadata a token's parameters allow (bit n for meta n; 0xFFFF for all, 0 for a bad token). */
    private static int metas(Block block, String[] parameters, boolean halves) {
        if (parameters.length == 0 || parameters[0].isEmpty()) {
            return 0xFFFF;
        }
        if (Character.isDigit(parameters[0].charAt(0))) {
            int metas = 0;
            for (int meta : Ctm.intList(parameters[0], ",")) {
                if (meta < 16) {
                    metas |= 1 << meta;
                }
            }
            return metas;
        }
        Map<IProperty<?>, List<Object>> wanted = new java.util.HashMap<>();
        for (String parameter : parameters) {
            int equals = parameter.indexOf('=');
            if (equals < 0) {
                return 0;
            }
            IProperty<?> property = null;
            for (IProperty<?> p : block.getDefaultState().getPropertyNames()) {
                if (p.getName().equals(parameter.substring(0, equals))) {
                    property = p;
                }
            }
            if (property == null) {
                return 0;
            }
            List<Object> values = new ArrayList<>();
            for (String text : parameter.substring(equals + 1).split(",")) {
                Object found = null;
                for (Object allowed : property.getAllowedValues()) {
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    String valueName = ((IProperty) property).getName((Comparable) allowed);
                    if (valueName.equals(text) || allowed.toString().equals(text)) {
                        found = allowed;
                    }
                }
                if (found == null) {
                    return 0;
                }
                values.add(found);
            }
            wanted.put(property, values);
        }
        int metas = 0;
        for (int meta = 0; meta < 16; meta++) {
            IBlockState state;
            try {
                state = block.getStateFromMeta(!halves && block == Blocks.double_plant && meta > 7 ? meta & 7 : meta);
            } catch (RuntimeException e) {
                state = block.getDefaultState();
            }
            boolean all = true;
            for (Map.Entry<IProperty<?>, List<Object>> entry : wanted.entrySet()) {
                if (!entry.getValue().contains(state.getValue(entry.getKey()))) {
                    all = false;
                    break;
                }
            }
            if (all) {
                metas |= 1 << meta;
            }
        }
        return metas;
    }

    /**
     * {@code completeResourceLocation} for the sprites the rules add: a name in OptiFine's folders is the file's own
     * path; null for the game's way ({@code textures/<name>.png}).
     */
    public static ResourceLocation location(ResourceLocation name, int mipmap) {
        String path = name.getResourcePath();
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.startsWith("mcpatcher/") || lower.startsWith("optifine/")) {
            String base = CtmDefaults.base(path);
            PackFiles files = packFiles;
            if (base != null && mipmap == 0 && (files == null || !files.has(path + ".png"))) {
                // A built-in tile: loaded from the vanilla texture it's made from (PackSprite makes it).
                return new ResourceLocation(name.getResourceDomain(), base);
            }
            return new ResourceLocation(name.getResourceDomain(), mipmap == 0 ? path + ".png" : path + "." + mipmap + ".png");
        }
        return null;
    }

    /** The model to draw the block {@code state} at {@code pos} of a chunk with: {@code model}, connected. */
    public static IBakedModel model(IBakedModel model, IBlockState state, BlockPos pos, IBlockAccess world) {
        Options.Level level = Options.CONNECTED_TEXTURES.get();
        boolean connected = level != Options.Level.OFF && (ctm != null || state.getBlock() instanceof BlockPane);
        boolean natural = Natural.active();
        boolean emissive = Emissive.active();
        if (world == null || !connected && !natural && !emissive) {
            return model;
        }
        return new Connected(model, state, pos, world, connected, level == Options.Level.FANCY, natural, emissive);
    }

    /** A model whose quads are the connected ones of another's at a place in the world. */
    private static final class Connected implements IBakedModel {
        private final IBakedModel model;
        private final IBlockState state;
        private final BlockPos pos;
        private final IBlockAccess world;
        private final boolean connected;
        private final boolean fancy;
        private final boolean natural;
        private final boolean emissive;

        Connected(IBakedModel model, IBlockState state, BlockPos pos, IBlockAccess world, boolean connected, boolean fancy,
                  boolean natural, boolean emissive) {
            this.model = model;
            this.state = state;
            this.pos = pos;
            this.world = world;
            this.connected = connected;
            this.fancy = fancy;
            this.natural = natural;
            this.emissive = emissive;
        }

        /** The lists whose overlays have been collected (bit 6: the general quads), so a second call adds none. */
        private int overlaid;

        @Override
        public List<BakedQuad> getFaceQuads(EnumFacing facing) {
            return quads(model.getFaceQuads(facing), facing);
        }

        @Override
        public List<BakedQuad> getGeneralQuads() {
            return quads(model.getGeneralQuads(), null);
        }

        /**
         * The quads in order, each replaced by what CTM makes of it. Overlays are collected only for a side the block
         * draws: the game's renderer asks for every side's quads before its side test.
         */
        private List<BakedQuad> quads(List<BakedQuad> quads, EnumFacing facing) {
            if (quads.isEmpty()) {
                return quads;
            }
            int bit = 1 << (facing == null ? 6 : facing.getIndex());
            sideDrawn = (overlaid & bit) == 0 && Overlays.collecting() ? 0 : -1;
            sideFacing = facing;
            overlaid |= bit;
            List<BakedQuad> out = null;
            for (int i = 0; i < quads.size(); i++) {
                BakedQuad quad = quads.get(i);
                Object replaced = quad(quad);
                if (replaced == quad) {
                    if (out != null) {
                        out.add(quad);
                    }
                    continue;
                }
                if (out == null) {
                    out = new ArrayList<>(quads.subList(0, i));
                }
                if (replaced instanceof BakedQuad single) {
                    out.add(single);
                } else if (replaced instanceof BakedQuad[] pieces) {
                    java.util.Collections.addAll(out, pieces);
                }
            }
            return out == null ? quads : out;
        }

        /**
         * Whether the quads being made get their overlays collected: -1 no, 1 yes, 0 if the block draws side
         * {@link #sideFacing}, asked only when a quad has overlays.
         */
        private int sideDrawn;
        private EnumFacing sideFacing;

        /** Whether the overlays of the quads being made are collected. */
        private boolean overlays() {
            if (sideDrawn == 0) {
                // The game's renderer asks for every side's quads before its side test.
                sideDrawn = sideFacing == null || state.getBlock().shouldSideBeRendered(world, pos.offset(sideFacing), sideFacing) ? 1 : -1;
            }
            return sideDrawn > 0;
        }

        /**
         * The quad, another, pieces of it (an array), or null to leave it out; overlays collected (see
         * {@link #sideDrawn}). Natural Textures turn a quad connected textures left as it was.
         */
        private Object quad(BakedQuad quad) {
            TextureAtlasSprite sprite = sprite(quad);
            if (sprite == null) {
                return quad;
            }
            Object result = connected ? connected(quad, sprite) : quad;
            if (result == quad && natural) {
                result = Natural.quad(quad, sprite, pos);
            }
            if (emissive) {
                if (result instanceof BakedQuad single) {
                    emissive(single, single == quad ? sprite : sprite(single));
                } else if (result instanceof BakedQuad[] pieces) {
                    for (BakedQuad piece : pieces) {
                        emissive(piece, sprite(piece));
                    }
                }
            }
            return result;
        }

        /** The emissive copy of a quad the block draws, if its sprite has one ({@link Emissive}), for {@link Overlays}. */
        private void emissive(BakedQuad quad, TextureAtlasSprite sprite) {
            TextureAtlasSprite emissive = Emissive.sprite(sprite);
            if (emissive == null || !overlays()) {
                return;
            }
            EnumFacing side = sideFacing != null ? sideFacing : flush(quad) ? quad.getFace() : null;
            Overlays.addEmissive(retextured(quad, sprite, emissive), side);
        }

        private Object connected(BakedQuad quad, TextureAtlasSprite sprite) {
            Block block = state.getBlock();
            if (block instanceof BlockPane && paneHidden(quad, sprite, block)) {
                return null;
            }
            Ctm rules = ctm;
            int id = Block.getIdFromBlock(block);
            if (rules == null || !rules.mayApply(sprite, id)) {
                return quad;
            }
            int side = quad.getFace().getIndex();
            View view = VIEWS.get();
            view.world = world;
            Ctm.Result result = RESULTS.get();
            rules.face(view, pos.getX(), pos.getY(), pos.getZ(), id, block.getMetaFromState(state), state, side, sprite, fancy,
                    fullQuad(quad), result);
            view.world = null;
            if (!result.overlayTiles.isEmpty() && overlays()) {
                Overlays.add(quad, result, state, model);
            }
            if (result.compactRule != null) {
                return compact(quad, sprite, side, result.compactRule, result.compactIndex);
            }
            if (result.icon == sprite || !(result.icon instanceof TextureAtlasSprite tile)) {
                return quad;
            }
            return retextured(quad, sprite, tile);
        }

        /** Pane caps: a pane's top strip against the same pane, and the ends of the caps over a stacked pane. */
        private boolean paneHidden(BakedQuad quad, TextureAtlasSprite sprite, Block block) {
            EnumFacing face = quad.getFace();
            if (sprite.getIconName().startsWith("minecraft:blocks/glass_pane_top") && world.getBlockState(pos.offset(face)) == state) {
                return true;
            }
            if (face != EnumFacing.UP && face != EnumFacing.DOWN) {
                return false;
            }
            int[] data = quad.getVertexData();
            int stride = data.length / 4;
            float y = face == EnumFacing.UP ? 1 : 0;
            float minX = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE;
            float maxZ = -Float.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                if (Float.intBitsToFloat(data[i * stride + 1]) != y) {
                    return false;
                }
                float x = Float.intBitsToFloat(data[i * stride]);
                float z = Float.intBitsToFloat(data[i * stride + 2]);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            BlockPos next = pos.offset(face);
            IBlockState other = world.getBlockState(next);
            if (other.getBlock() != block || block instanceof BlockStainedGlassPane
                    && other.getValue(BlockStainedGlassPane.COLOR) != state.getValue(BlockStainedGlassPane.COLOR)) {
                return false;
            }
            IBlockState actual = block.getActualState(other, world, next);
            float midX = (minX + maxX) / 2;
            float midZ = (minZ + maxZ) / 2;
            if (midX < 0.4F) {
                return actual.getValue(BlockPane.WEST);
            }
            if (midX > 0.6F) {
                return actual.getValue(BlockPane.EAST);
            }
            if (midZ < 0.4F) {
                return actual.getValue(BlockPane.NORTH);
            }
            if (midZ > 0.6F) {
                return actual.getValue(BlockPane.SOUTH);
            }
            return true;
        }

        @Override
        public boolean isAmbientOcclusion() {
            return model.isAmbientOcclusion();
        }

        @Override
        public boolean isGui3d() {
            return model.isGui3d();
        }

        @Override
        public boolean isBuiltInRenderer() {
            return model.isBuiltInRenderer();
        }

        @Override
        public TextureAtlasSprite getParticleTexture() {
            return model.getParticleTexture();
        }

        @Override
        public ItemCameraTransforms getItemCameraTransforms() {
            return model.getItemCameraTransforms();
        }
    }

    /** Whether a quad lies on its face's side of the block (where the game lights it from the neighbour there). */
    private static boolean flush(BakedQuad quad) {
        int[] data = quad.getVertexData();
        int stride = data.length / 4;
        EnumFacing face = quad.getFace();
        int axis = face.getAxis().ordinal();
        float depth = face.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 : 0;
        for (int i = 0; i < 4; i++) {
            if (Math.abs(Float.intBitsToFloat(data[i * stride + axis]) - depth) > 1.0E-4F) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a quad spans its face's whole block side (only the two in-plane axes are checked). Without Forge the
     * corners are compared exactly. Forge bakes every model through a matrix, unrotated ones too, which leaves corners
     * a little off 0 and 1 (1.0000001, -1.2E-7): so with Forge they count within a small margin.
     */
    private static boolean fullQuad(BakedQuad quad) {
        int[] data = quad.getVertexData();
        int stride = data.length / 4;
        int axis = quad.getFace().getAxis().ordinal();
        float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
        float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int i = 0; i < 4; i++) {
            for (int c = 0; c < 3; c++) {
                float value = Float.intBitsToFloat(data[i * stride + c]);
                min[c] = Math.min(min[c], value);
                max[c] = Math.max(max[c], value);
            }
        }
        float margin = FORGE ? 1e-5F : 0;
        for (int c = 0; c < 3; c++) {
            if (c != axis && (Math.abs(min[c]) > margin || Math.abs(max[c] - 1) > margin)) {
                return false;
            }
        }
        return true;
    }

    /** The quad with the same part of {@code to} as it shows of {@code from}. */
    static BakedQuad retextured(BakedQuad quad, TextureAtlasSprite from, TextureAtlasSprite to) {
        int[] data = quad.getVertexData().clone();
        int stride = data.length / 4;
        for (int i = 0; i < 4; i++) {
            float su = (Float.intBitsToFloat(data[i * stride + 4]) - from.getMinU()) / (from.getMaxU() - from.getMinU()) * 16.0F;
            float sv = (Float.intBitsToFloat(data[i * stride + 5]) - from.getMinV()) / (from.getMaxV() - from.getMinV()) * 16.0F;
            data[i * stride + 4] = Float.floatToRawIntBits(to.getInterpolatedU(su));
            data[i * stride + 5] = Float.floatToRawIntBits(to.getInterpolatedV(sv));
        }
        return new BakedQuad(data, quad.getTintIndex(), quad.getFace());
    }

    /** {@code ctm_compact}: the quad as pieces of the rule's five tiles for a 47-index. */
    private static Object compact(BakedQuad quad, TextureAtlasSprite sprite, int side, Ctm.Rule rule, int index) {
        int[] pieces = Ctm.Compact.pieces(index);
        if (pieces[0] < 0) {
            Object tile = rule.tiles[pieces[1]];
            return tile instanceof TextureAtlasSprite t ? retextured(quad, sprite, t) : quad;
        }
        List<BakedQuad> out = new ArrayList<>();
        for (int p = 0; p < pieces.length; p += 2) {
            Object tile = rule.tiles[pieces[p + 1]];
            if (tile instanceof TextureAtlasSprite t) {
                out.add(piece(quad, sprite, side, Ctm.Compact.RECT[pieces[p]], t));
            }
        }
        return out.toArray(new BakedQuad[0]);
    }

    /** One piece: the quad cut to a rectangle of its sprite's 16x16 space, showing that part of {@code tile}. */
    private static BakedQuad piece(BakedQuad quad, TextureAtlasSprite sprite, int side, int[] rect, TextureAtlasSprite tile) {
        int[] data = quad.getVertexData().clone();
        int stride = data.length / 4;
        float x1 = rect[0];
        float y1 = rect[1];
        float x2 = rect[2];
        float y2 = rect[3];
        for (int i = 0; i < 4; i++) {
            int at = i * stride;
            float x = Float.intBitsToFloat(data[at]);
            float y = Float.intBitsToFloat(data[at + 1]);
            float z = Float.intBitsToFloat(data[at + 2]);
            float su = (Float.intBitsToFloat(data[at + 4]) - sprite.getMinU()) / (sprite.getMaxU() - sprite.getMinU()) * 16.0F;
            float sv = (Float.intBitsToFloat(data[at + 5]) - sprite.getMinV()) / (sprite.getMaxV() - sprite.getMinV()) * 16.0F;
            float cu;
            float cv;
            switch (side) {
                case 0 -> {
                    cu = x;
                    cv = 1 - z;
                }
                case 1 -> {
                    cu = x;
                    cv = z;
                }
                case 2 -> {
                    cu = 1 - x;
                    cv = 1 - y;
                }
                case 3 -> {
                    cu = x;
                    cv = 1 - y;
                }
                case 4 -> {
                    cu = z;
                    cv = 1 - y;
                }
                default -> {
                    cu = 1 - z;
                    cv = 1 - y;
                }
            }
            if (su < x1) {
                cu += (x1 - su) / 15.968F;
                su = x1;
            }
            if (su > x2) {
                cu -= (su - x2) / 15.968F;
                su = x2;
            }
            if (sv < y1) {
                cv += (y1 - sv) / 15.968F;
                sv = y1;
            }
            if (sv > y2) {
                cv -= (sv - y2) / 15.968F;
                sv = y2;
            }
            switch (side) {
                case 0 -> {
                    x = cu;
                    z = 1 - cv;
                }
                case 1 -> {
                    x = cu;
                    z = cv;
                }
                case 2 -> {
                    x = 1 - cu;
                    y = 1 - cv;
                }
                case 3 -> {
                    x = cu;
                    y = 1 - cv;
                }
                case 4 -> {
                    z = cu;
                    y = 1 - cv;
                }
                default -> {
                    z = 1 - cu;
                    y = 1 - cv;
                }
            }
            data[at] = Float.floatToRawIntBits(x);
            data[at + 1] = Float.floatToRawIntBits(y);
            data[at + 2] = Float.floatToRawIntBits(z);
            data[at + 4] = Float.floatToRawIntBits(tile.getMinU() + (tile.getMaxU() - tile.getMinU()) * su / 16.0F);
            data[at + 5] = Float.floatToRawIntBits(tile.getMinV() + (tile.getMaxV() - tile.getMinV()) * sv / 16.0F);
        }
        return new BakedQuad(data, quad.getTintIndex(), quad.getFace());
    }

    /** The neighbours as the rules see them. */
    private static final class View implements Ctm.View {
        IBlockAccess world;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        private IBlockState at(int x, int y, int z) {
            return world.getBlockState(cursor.set(x, y, z));
        }

        @Override
        public int id(int x, int y, int z) {
            return Block.getIdFromBlock(at(x, y, z).getBlock());
        }

        @Override
        public int meta(int x, int y, int z) {
            IBlockState state = at(x, y, z);
            return state.getBlock().getMetaFromState(state);
        }

        @Override
        public Object state(int x, int y, int z) {
            return at(x, y, z);
        }

        @Override
        public boolean air(int x, int y, int z) {
            return at(x, y, z) == Blocks.air.getDefaultState();
        }

        @Override
        public Object material(int x, int y, int z) {
            return at(x, y, z).getBlock().getMaterial();
        }

        /** A neighbour's icon: the sprite of the first quad of that side of the block's model there. */
        @Override
        public Object icon(int x, int y, int z, int side) {
            IBlockState state = at(x, y, z);
            BlockPos pos = new BlockPos(x, y, z);
            IBlockState actual = state.getBlock().getActualState(state, world, pos);
            IBakedModel model = Minecraft.getMinecraft().getBlockRendererDispatcher().getBlockModelShapes().getModelForState(actual);
            if (model == null) {
                return null;
            }
            EnumFacing facing = EnumFacing.getFront(side);
            List<BakedQuad> quads = model.getFaceQuads(facing);
            if (!quads.isEmpty()) {
                return sprite(quads.get(0));
            }
            for (BakedQuad quad : model.getGeneralQuads()) {
                if (quad.getFace() == facing) {
                    return sprite(quad);
                }
            }
            return null;
        }

        @Override
        public String biome(int x, int z) {
            BiomeGenBase biome = world.getBiomeGenForCoords(cursor.set(x, 64, z));
            return biome == null ? "" : biome.biomeName.replace(" ", "").toLowerCase(Locale.ROOT);
        }

        @Override
        public String customName(int x, int y, int z) {
            TileEntity entity = world.getTileEntity(cursor.set(x, y, z));
            return entity instanceof IWorldNameable named && named.hasCustomName() ? named.getName() : null;
        }

        @Override
        public boolean opaqueCube(int x, int y, int z) {
            return at(x, y, z).getBlock().isOpaqueCube();
        }

        @Override
        public boolean fullCube(int x, int y, int z) {
            Block block = at(x, y, z).getBlock();
            return block.isFullCube() || block instanceof BlockGlass || block instanceof BlockStainedGlass;
        }

        @Override
        public boolean snowLayer(int x, int y, int z) {
            return at(x, y, z).getBlock() == Blocks.snow_layer;
        }

        @Override
        public int pillar(int id) {
            Block block = Block.getBlockById(id);
            return block instanceof BlockRotatedPillar ? 1 : block instanceof BlockQuartz ? 2 : 0;
        }
    }
}
