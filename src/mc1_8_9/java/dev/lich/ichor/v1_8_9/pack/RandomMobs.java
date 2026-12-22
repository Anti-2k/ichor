package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.pack.RandomEntities;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.passive.EntityWolf;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IWorldNameable;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;

import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Random entity textures ({@link RandomEntities}) as OptiFine on 1.8.9 applies them: while
 * {@code RenderGlobal.renderEntities} draws an entity (or the block entity dispatcher a block entity in the world),
 * every texture it binds goes through {@link #texture} ({@code TextureManagerMixin}). Where an entity spawned is noted
 * when the world adds it ({@link #spawned}), as the rules ask about the spawn position and biome.
 */
public final class RandomMobs {
    private static volatile RandomEntities current;
    private static final RandomEntities.Subject SUBJECT = new RandomEntities.Subject();
    private static final Map<String, ResourceLocation> LOCATIONS = new ConcurrentHashMap<>();
    private static Entity entity;
    private static TileEntity tileEntity;
    private static boolean working;

    private RandomMobs() {
    }

    /** Where an entity spawned, kept on it by {@code EntityMixin}. */
    public interface Spawned {
        Spawn ichor$spawn();

        void ichor$setSpawn(Spawn spawn);
    }

    /** The spawn position, its biome id, and the id the textures are picked by. */
    public record Spawn(int x, int y, int z, int biome, int id) {
    }

    /** Reads the packs' rules anew (on every resource reload and when the setting changes). */
    public static void reload(IResourceManager resources) {
        LOCATIONS.clear();
        if (!Options.RANDOM_ENTITIES.on()) {
            current = null;
            return;
        }
        PackFiles files = Packs.files();
        current = new RandomEntities(new RandomEntities.Host() {
            @Override
            public boolean rules189() {
                return true;
            }

            @Override
            public boolean[] biomes(String value) {
                return RandomMobs.biomes(value);
            }

            @Override
            public InputStream open(String path) {
                try {
                    return resources.getResource(new ResourceLocation(path)).getInputStream();
                } catch (Exception e) {
                    return null;
                }
            }

            @Override
            public boolean has(String path) {
                return files.has(path);
            }

            @Override
            public PackFiles files() {
                return files;
            }
        });
    }

    /** OptiFine's biome list: names without spaces, any case, {@code nether} for Hell; {@code !} for all but those. */
    public static boolean[] biomes(String value) {
        String text = value.trim();
        boolean negate = text.startsWith("!");
        if (negate) {
            text = text.substring(1);
        }
        BiomeGenBase[] all = BiomeGenBase.getBiomeGenArray();
        boolean[] table = new boolean[all.length];
        for (String name : text.split(" +")) {
            if (name.isEmpty()) {
                continue;
            }
            String n = name.toLowerCase(Locale.ROOT);
            BiomeGenBase found = n.equals("nether") ? BiomeGenBase.hell : null;
            for (int i = 0; found == null && i < all.length; i++) {
                if (all[i] != null && all[i].biomeName.replace(" ", "").toLowerCase(Locale.ROOT).equals(n)) {
                    found = all[i];
                }
            }
            if (found != null) {
                table[found.biomeID] = true;
            }
        }
        if (negate) {
            for (int i = 0; i < table.length; i++) {
                table[i] = !table[i];
            }
        }
        return table;
    }

    /** The world added an entity: where it spawned. */
    public static void spawned(Entity e, World world) {
        if (world == null) {
            return;
        }
        BlockPos pos = e.getPosition();
        BiomeGenBase biome = world.getBiomeGenForCoords(pos);
        ((Spawned) e).ichor$setSpawn(new Spawn(pos.getX(), pos.getY(), pos.getZ(), biome == null ? -1 : biome.biomeID,
                (int) (e.getUniqueID().getLeastSignificantBits() & 0x7FFFFFFFL)));
    }

    /** {@code renderEntities} starts drawing an entity. */
    public static void begin(Entity e) {
        entity = e;
    }

    public static void end() {
        entity = null;
    }

    /** The block entity dispatcher starts drawing a block entity. */
    public static void beginTile(TileEntity e) {
        tileEntity = e;
    }

    public static void endTile() {
        tileEntity = null;
    }

    /** Whether a texture has alternatives in the packs (with the setting on). */
    public static boolean varies(String path) {
        RandomEntities random = current;
        return random != null && random.varies(path);
    }

    /** The texture to bind in place of this one for the entity being drawn. */
    public static ResourceLocation texture(ResourceLocation location) {
        RandomEntities random = current;
        if (random == null || working || location == null) {
            return location;
        }
        Entity e = entity;
        TileEntity tile = e == null ? tileEntity : null;
        if (e == null && (tile == null || tile.getWorld() == null)) {
            return location;
        }
        String path = location.getResourcePath();
        if (!path.startsWith("textures/") && !path.startsWith("horse/") || !location.getResourceDomain().equals("minecraft")) {
            return location;
        }
        working = true;
        try {
            if (!random.replaces(path)) {
                return location;
            }
            RandomEntities.Subject s = SUBJECT;
            if (e != null) {
                subject(s, e);
            } else {
                subject(s, tile);
            }
            String replaced = random.texture(path, s);
            return replaced == null ? location : LOCATIONS.computeIfAbsent(replaced, ResourceLocation::new);
        } finally {
            working = false;
        }
    }

    private static void subject(RandomEntities.Subject s, Entity e) {
        Spawn spawn = ((Spawned) e).ichor$spawn();
        s.id = spawn != null ? spawn.id() : (int) (e.getUniqueID().getLeastSignificantBits() & 0x7FFFFFFFL);
        s.biome = spawn != null ? spawn.biome() : -1;
        s.hasPosition = spawn != null;
        s.y = spawn != null ? spawn.y() : 0;
        s.living = e instanceof EntityLivingBase;
        if (e instanceof EntityLivingBase living) {
            s.health = (int) living.getHealth();
            s.maxHealth = (int) living.getMaxHealth();
            s.child = living.isChild();
        } else {
            s.health = 0;
            s.maxHealth = 0;
            s.child = false;
        }
        s.name = e.hasCustomName() ? e.getCustomNameTag() : null;
        s.villager = e instanceof EntityVillager;
        if (e instanceof EntityVillager villager) {
            s.profession = villager.getProfession();
            s.career = villager.careerId;
        }
        s.wolf = e instanceof EntityWolf;
        s.collar = e instanceof EntityWolf wolf && wolf.isTamed() ? wolf.getCollarColor().getMetadata() : -1;
        world(s);
    }

    private static void subject(RandomEntities.Subject s, TileEntity e) {
        BlockPos pos = e.getPos();
        s.id = dev.lich.ichor.pack.Formats.random(pos.getX(), pos.getY(), pos.getZ(), e.getBlockMetadata());
        BiomeGenBase biome = e.getWorld().getBiomeGenForCoords(pos);
        s.biome = biome == null ? -1 : biome.biomeID;
        s.hasPosition = true;
        s.y = pos.getY();
        s.living = false;
        s.health = -1;
        s.maxHealth = -1;
        s.child = false;
        s.name = e instanceof IWorldNameable nameable && nameable.hasCustomName() ? nameable.getName() : null;
        s.villager = false;
        s.wolf = false;
        s.collar = -1;
        world(s);
    }

    private static void world(RandomEntities.Subject s) {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        s.world = world != null;
        if (world != null) {
            s.moonPhase = world.getMoonPhase();
            s.dayTime = (int) world.getWorldInfo().getWorldTime();
            s.weather = world.getThunderStrength(0.0F) > 0.5F ? 2 : world.getRainStrength(0.0F) > 0.5F ? 1 : 0;
        }
    }
}
