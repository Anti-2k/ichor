package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.shaderpack.WorldState;
import dev.lich.ichor.v1_7_10.pack.Colors;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import org.lwjgl.opengl.GL11;

import java.util.Locale;

/**
 * What a shader pack needs of Minecraft 1.7.10: the world's state for its uniforms, the profiler sections of the game's
 * world renderer passed on to {@link ShaderWorld}, and the state around the hand, which is drawn early.
 */
public final class ShaderPacks {
    private static final WorldState STATE = new WorldState();

    private ShaderPacks() {
    }

    /** The profiler section the world renderer is about to begin. */
    public static void section(Minecraft mc, String name, float partialTicks) {
        if (name.equals("clear")) {
            if (ShaderWorld.on()) {
                fill(mc, partialTicks);
            }
            ShaderWorld.begin(STATE, ShaderIds.INSTANCE);
        } else if (name.equals("frustrum")) {
            ShaderWorld.camera();
            Shadows.draw(mc, STATE.cameraX, STATE.cameraY, STATE.cameraZ, partialTicks);
        }
        ShaderWorld.section(name);
    }

    /** On every reload of the resources. */
    static void reload(IResourceManager resources) {
        ShaderWorld.resourcesChanged();
    }

    /** An entity or block entity is drawn next ({@link ShaderIds}), until {@link #drawn}. */
    public static void drawing(Entity entity) {
        ShaderIds.drawing(entity);
    }

    public static void drawing(TileEntity entity) {
        ShaderIds.drawing(entity);
    }

    public static void drawn() {
        ShaderIds.drawn();
    }

    /** Whether the hand is drawn before this section: with the world, ahead of the weather and what's translucent. */
    public static boolean handBefore(String section) {
        return section.equals("weather") && ShaderWorld.drawing();
    }

    /** The state the game draws the hand in, after the world. */
    public static void beginHand() {
        ShaderWorld.beginHand();
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_FOG);
    }

    /** Back to the state the weather is drawn in. */
    public static void endHand() {
        ShaderWorld.endHand();
        GL11.glEnable(GL11.GL_FOG);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_CULL_FACE);
    }

    private static void fill(Minecraft mc, float partialTicks) {
        WorldState s = STATE;
        World world = mc.theWorld;
        EntityLivingBase view = mc.renderViewEntity;
        s.dimension = world.provider.dimensionId;
        s.surface = world.provider.isSurfaceWorld();
        s.partialTicks = partialTicks;
        s.worldTime = world.getWorldTime();
        s.moonPhase = world.getMoonPhase();
        s.celestialAngle = world.getCelestialAngle(partialTicks);
        s.rainStrength = world.getRainStrength(partialTicks);
        s.cameraX = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
        s.cameraY = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks;
        s.cameraZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;
        // The player's position is its eye here.
        s.eyeHeight = 1.62F - view.yOffset;
        int light = view.getBrightnessForRender(partialTicks);
        s.eyeBlockLight = light & 0xFFFF;
        s.eyeSkyLight = light >> 16;
        Material at = ActiveRenderInfo.getBlockAtEntityViewpoint(world, view, partialTicks).getMaterial();
        s.eyeInWater = at == Material.water ? 1 : at == Material.lava ? 2 : 0;
        s.nightVision = mc.thePlayer.isPotionActive(Potion.nightVision)
                ? mc.entityRenderer.getNightVisionBrightness(mc.thePlayer, partialTicks) : 0;
        PotionEffect blind = mc.thePlayer.getActivePotionEffect(Potion.blindness);
        s.blindness = blind == null ? 0 : Math.min(1, blind.getDuration() / 20F);
        s.screenBrightness = mc.gameSettings.gammaSetting;
        s.hideGui = mc.gameSettings.hideGUI;
        s.renderDistanceChunks = mc.gameSettings.renderDistanceChunks;
        ItemStack held = mc.thePlayer.getHeldItem();
        Item item = held == null ? null : held.getItem();
        Block block = item == null ? null : Block.getBlockFromItem(item);
        s.heldItem = item == null ? -1 : ShaderIds.INSTANCE.item(item);
        s.heldItemLight = block == null ? 0 : block.getLightValue();
        Vec3 sky = Colors.sky(world.getSkyColor(view, partialTicks), world);
        s.skyColor[0] = (float) sky.xCoord;
        s.skyColor[1] = (float) sky.yCoord;
        s.skyColor[2] = (float) sky.zCoord;
        biome(s, world);
        s.flags[0] = view.isEntityAlive();
        s.flags[1] = view.isBurning();
        s.flags[4] = view.hurtTime > 0;
        s.flags[5] = view.handleLavaMovement();
        s.flags[6] = view.isInWater();
        s.flags[7] = view.isInvisible();
        s.flags[8] = view.onGround;
        s.flags[9] = view.riddenByEntity != null;
        s.flags[10] = view.isRiding();
        s.flags[11] = view.isSneaking();
        s.flags[12] = view.isSprinting();
        s.flags[13] = view.isWet();
    }

    private static void biome(WorldState s, World world) {
        if (s.biomes.isEmpty()) {
            for (BiomeGenBase biome : BiomeGenBase.getBiomeGenArray()) {
                if (biome != null && biome.biomeName != null) {
                    s.biomes.putIfAbsent(biome.biomeName.trim().toUpperCase(Locale.ROOT).replace(' ', '_'), biome.biomeID);
                }
            }
        }
        int x = MathHelper.floor_double(s.cameraX);
        int y = MathHelper.floor_double(s.cameraY);
        int z = MathHelper.floor_double(s.cameraZ);
        BiomeGenBase biome = world.getBiomeGenForCoords(x, z);
        s.temperature = biome.getFloatTemperature(x, y, z);
        s.biome = biome.biomeID;
        s.rainfall = biome.getFloatRainfall();
        boolean falls = biome.getEnableSnow() || biome.canSpawnLightningBolt();
        s.precipitation = !falls ? 0 : s.temperature >= 0.15F ? 1 : 2;
    }
}
