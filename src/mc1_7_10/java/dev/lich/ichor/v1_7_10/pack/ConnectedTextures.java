package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.Ctm;
import dev.lich.ichor.pack.CtmDefaults;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.block.Block;
import net.minecraft.block.BlockQuartz;
import net.minecraft.block.BlockRotatedPillar;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringTokenizer;

/**
 * 1.7.10's connected textures ({@link Ctm}, as OptiFine on 1.7.10 has them): the rules are read and their tiles
 * registered in the block atlas just before it's stitched ({@code TextureMapMixin}), and the game's face renderers
 * ({@code RenderBlocksMixin}) and the mod's mesher ask {@link #icon} for each face's texture.
 */
public final class ConnectedTextures {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static volatile Ctm ctm;
    /** The sprites added to the block atlas for the rules, removed again before the next reload adds its own. */
    private static final Set<String> added = new HashSet<>();
    /** The packs of the last load, for {@link #location}: a pack's own tile wins over a built-in one's vanilla texture. */
    private static volatile PackFiles packFiles;
    private static final ThreadLocal<Ctm.Result> RESULTS = ThreadLocal.withInitial(Ctm.Result::new);
    private static final ThreadLocal<View> VIEWS = ThreadLocal.withInitial(View::new);

    private ConnectedTextures() {
    }

    /**
     * At the start of {@code TextureMap.loadTextureAtlas} for the block atlas: the rules of the packs now on, their
     * tiles added to {@code sprites} (the atlas's registered sprites by name).
     */
    public static void load(Map<String, TextureAtlasSprite> sprites, IResourceManager resources) {
        for (String name : added) {
            sprites.remove(name);
        }
        added.clear();
        Ctm.Host host = new Ctm.Host() {
            @Override
            public boolean rules189() {
                return false;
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
                return sprites.get(name);
            }

            @Override
            public Object tintState(String value) {
                return null;
            }
        };
        PackFiles files = Packs.files();
        packFiles = files;
        Ctm loaded = Ctm.load(files, host, CtmDefaults.rules(files));
        ctm = loaded.size() > 0 ? loaded : null;
        if (loaded.size() > 0) {
            LOG.info("Ichor: {} connected texture rules, {} tiles", loaded.size(), added.size());
        }
    }

    /** A sprite of the block atlas by name, added if the atlas doesn't have it (slashes allowed). */
    private static TextureAtlasSprite register(Map<String, TextureAtlasSprite> sprites, String name) {
        TextureAtlasSprite sprite = sprites.get(name);
        if (sprite == null) {
            sprite = new PackSprite(name);
            sprites.put(name, sprite);
            added.add(name);
        }
        return sprite;
    }

    /** matchBlocks on 1.7.10: block ids or names, and ranges of ids. */
    private static Ctm.MatchBlock[] blocks(String value) {
        List<Ctm.MatchBlock> blocks = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ,");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken().trim();
            int dash = token.indexOf('-');
            if (dash > 0) {
                int from = id(token.substring(0, dash));
                int to = id(token.substring(dash + 1));
                if (from >= 0 && to >= from) {
                    for (int id = from; id <= to; id++) {
                        blocks.add(new Ctm.MatchBlock(id, -1));
                    }
                }
                continue;
            }
            int id = id(token);
            if (id >= 0) {
                blocks.add(new Ctm.MatchBlock(id, -1));
            }
        }
        return blocks.isEmpty() ? null : blocks.toArray(new Ctm.MatchBlock[0]);
    }

    private static int id(String token) {
        if (!token.isEmpty() && Character.isDigit(token.charAt(0))) {
            try {
                return Integer.parseInt(token);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        Block block = Block.getBlockFromName(token);
        return block == null ? -1 : Block.getIdFromBlock(block);
    }

    /**
     * {@code completeResourceLocation} for the sprites the rules add: a name in OptiFine's folders is the file's own
     * path; null for the game's way ({@code textures/blocks/<name>.png}).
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

    /** The texture of face {@code side} of the block at x, y, z for the drawing of a chunk, connected if a rule says so. */
    public static IIcon icon(IBlockAccess world, Block block, int x, int y, int z, int side, IIcon icon) {
        Ctm rules = ctm;
        if (rules == null || world == null || icon == null || Options.CONNECTED_TEXTURES.get() == Options.Level.OFF) {
            return icon;
        }
        int id = Block.getIdFromBlock(block);
        if (!rules.mayApply(icon, id)) {
            return icon;
        }
        View view = VIEWS.get();
        view.world = world;
        Ctm.Result result = RESULTS.get();
        rules.face(view, x, y, z, id, world.getBlockMetadata(x, y, z), null, side, icon,
                Options.CONNECTED_TEXTURES.get() == Options.Level.FANCY, true, result);
        view.world = null;
        return (IIcon) result.icon;
    }

    /** The neighbours as the rules see them. */
    private static final class View implements Ctm.View {
        IBlockAccess world;

        @Override
        public int id(int x, int y, int z) {
            return Block.getIdFromBlock(world.getBlock(x, y, z));
        }

        @Override
        public int meta(int x, int y, int z) {
            return world.getBlockMetadata(x, y, z);
        }

        @Override
        public Object state(int x, int y, int z) {
            return null;
        }

        @Override
        public boolean air(int x, int y, int z) {
            return false;
        }

        @Override
        public Object material(int x, int y, int z) {
            return world.getBlock(x, y, z).getMaterial();
        }

        @Override
        public Object icon(int x, int y, int z, int side) {
            return world.getBlock(x, y, z).getIcon(side, world.getBlockMetadata(x, y, z));
        }

        @Override
        public String biome(int x, int z) {
            BiomeGenBase biome = world.getBiomeGenForCoords(x, z);
            return biome == null ? "" : biome.biomeName.replace(" ", "").toLowerCase(Locale.ROOT);
        }

        @Override
        public String customName(int x, int y, int z) {
            return null;
        }

        @Override
        public boolean opaqueCube(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean fullCube(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean snowLayer(int x, int y, int z) {
            return false;
        }

        @Override
        public int pillar(int id) {
            Block block = Block.getBlockById(id);
            return block instanceof BlockRotatedPillar ? 1 : block instanceof BlockQuartz ? 2 : 0;
        }
    }
}
