package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.CustomGuis;
import dev.lich.ichor.pack.Formats;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiEnchantment;
import net.minecraft.client.gui.GuiHopper;
import net.minecraft.client.gui.GuiMerchant;
import net.minecraft.client.gui.GuiRepair;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiBeacon;
import net.minecraft.client.gui.inventory.GuiBrewingStand;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiCrafting;
import net.minecraft.client.gui.inventory.GuiDispenser;
import net.minecraft.client.gui.inventory.GuiFurnace;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.gui.inventory.GuiScreenHorseInventory;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityDispenser;
import net.minecraft.tileentity.TileEntityDropper;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resource packs' container GUI textures ({@link CustomGuis}), OptiFine 1.8.9's format on 1.7.10 (villagers have no
 * careers here): read on every resource reload while Custom GUIs is on; when the game binds a texture under
 * {@code textures/gui/} with a container open ({@code TextureManagerMixin}, after random mobs), the open container is
 * described (at the block or entity the player last clicked, {@code PlayerControllerMPMixin}) and the first matching
 * rule's texture bound instead.
 */
public final class Guis {
    private static volatile CustomGuis guis;
    private static final Map<String, ResourceLocation> LOCATIONS = new ConcurrentHashMap<>();
    private static int[] lastBlock;
    private static Entity lastEntity;

    private Guis() {
    }

    public static void reload(IResourceManager resources) {
        LOCATIONS.clear();
        if (!Options.CUSTOM_GUIS.on()) {
            guis = null;
            return;
        }
        Formats.Files files = Packs.resources(resources);
        guis = CustomGuis.load(new CustomGuis.Host() {
            @Override
            public boolean[] biomes(String value) {
                return RandomMobs.biomes(value);
            }

            @Override
            public InputStream open(String path) {
                return files.open(path);
            }

            @Override
            public boolean has(String path) {
                return files.has(path);
            }

            @Override
            public PackFiles files() {
                return files.files();
            }
        });
    }

    /** A block the player clicked (hit, damaged or used). */
    public static void clickedBlock(int x, int y, int z) {
        lastBlock = new int[]{x, y, z};
    }

    /** An entity the player used. */
    public static void clickedEntity(Entity entity) {
        lastEntity = entity;
    }

    /** The texture to bind for {@code location}: a custom GUI's, or the location itself. */
    public static ResourceLocation texture(ResourceLocation location) {
        CustomGuis rules = guis;
        if (rules == null) {
            return location;
        }
        Minecraft mc = Minecraft.getMinecraft();
        GuiScreen screen = mc.currentScreen;
        if (!(screen instanceof GuiContainer) || !"minecraft".equals(location.getResourceDomain())
                || !location.getResourcePath().startsWith("textures/gui/") || mc.theWorld == null) {
            return location;
        }
        CustomGuis.Subject subject = subject(mc, screen, mc.theWorld);
        if (subject == null) {
            return location;
        }
        Map<String, String> textures = rules.textures(subject);
        String path = textures == null ? null : textures.get(location.getResourcePath());
        return path == null ? location : LOCATIONS.computeIfAbsent(path, ResourceLocation::new);
    }

    private static CustomGuis.Subject subject(Minecraft mc, GuiScreen screen, World world) {
        if (screen instanceof GuiContainerCreative || screen instanceof GuiInventory) {
            int x = MathHelper.floor_double(mc.thePlayer.posX);
            int y = MathHelper.floor_double(mc.thePlayer.posY + 0.5);
            int z = MathHelper.floor_double(mc.thePlayer.posZ);
            return at(screen instanceof GuiInventory ? CustomGuis.Container.INVENTORY : CustomGuis.Container.CREATIVE, world, new int[]{x, y, z}, null);
        }
        int[] pos = lastBlock;
        if (pos != null) {
            CustomGuis.Container container = null;
            if (screen instanceof GuiRepair) {
                container = CustomGuis.Container.ANVIL;
            } else if (screen instanceof GuiBeacon) {
                container = CustomGuis.Container.BEACON;
            } else if (screen instanceof GuiBrewingStand) {
                container = CustomGuis.Container.BREWING_STAND;
            } else if (screen instanceof GuiChest) {
                container = CustomGuis.Container.CHEST;
            } else if (screen instanceof GuiCrafting) {
                container = CustomGuis.Container.CRAFTING;
            } else if (screen instanceof GuiDispenser) {
                container = CustomGuis.Container.DISPENSER;
            } else if (screen instanceof GuiEnchantment) {
                container = CustomGuis.Container.ENCHANTMENT;
            } else if (screen instanceof GuiFurnace) {
                container = CustomGuis.Container.FURNACE;
            } else if (screen instanceof GuiHopper) {
                container = CustomGuis.Container.HOPPER;
            }
            if (container != null) {
                CustomGuis.Subject s = at(container, world, pos, name(screen));
                TileEntity tile = world.getTileEntity(pos[0], pos[1], pos[2]);
                switch (container) {
                    case BEACON -> {
                        if (tile instanceof TileEntityBeacon) {
                            NBTTagCompound nbt = new NBTTagCompound();
                            tile.writeToNBT(nbt);
                            s.beaconLevels = nbt.getInteger("Levels");
                        }
                    }
                    case CHEST -> {
                        if (tile instanceof TileEntityChest chest) {
                            s.large = chest.adjacentChestXNeg != null || chest.adjacentChestXPos != null
                                    || chest.adjacentChestZNeg != null || chest.adjacentChestZPos != null;
                            s.trapped = chest.func_145980_j() == 1;
                            s.christmas = CustomGuis.CHRISTMAS;
                        } else if (tile instanceof TileEntityEnderChest) {
                            s.ender = true;
                        } else {
                            return null;
                        }
                    }
                    case DISPENSER -> {
                        if (tile instanceof TileEntityDispenser) {
                            s.variant = tile instanceof TileEntityDropper ? "dropper" : "dispenser";
                        }
                    }
                    default -> {
                    }
                }
                return s;
            }
        }
        Entity entity = lastEntity;
        if (entity != null) {
            int[] at = {MathHelper.floor_double(entity.posX), MathHelper.floor_double(entity.posY + 0.5), MathHelper.floor_double(entity.posZ)};
            if (screen instanceof GuiScreenHorseInventory) {
                CustomGuis.Subject s = at(CustomGuis.Container.HORSE, world, at, entity.getCommandSenderName());
                if (entity instanceof EntityHorse horse) {
                    s.variant = switch (horse.getHorseType()) {
                        case 0 -> "horse";
                        case 1 -> "donkey";
                        case 2 -> "mule";
                        default -> null;
                    };
                }
                return s;
            }
            if (screen instanceof GuiMerchant && entity instanceof EntityVillager villager) {
                CustomGuis.Subject s = at(CustomGuis.Container.VILLAGER, world, at, entity.getCommandSenderName());
                s.profession = villager.getProfession();
                s.career = 0;
                return s;
            }
        }
        return null;
    }

    private static CustomGuis.Subject at(CustomGuis.Container container, World world, int[] pos, String name) {
        CustomGuis.Subject s = new CustomGuis.Subject();
        s.container = container;
        s.biome = world.getBiomeGenForCoords(pos[0], pos[2]).biomeID;
        s.y = pos[1];
        s.name = name;
        return s;
    }

    /** The container's name as its screen shows it (unformatted). */
    private static String name(GuiScreen screen) {
        IInventory inventory = null;
        if (screen instanceof GuiBeacon beacon) {
            inventory = beacon.tileBeacon;
        } else if (screen instanceof GuiBrewingStand brewing) {
            inventory = brewing.tileBrewingStand;
        } else if (screen instanceof GuiChest chest) {
            inventory = chest.lowerChestInventory;
        } else if (screen instanceof GuiDispenser dispenser) {
            inventory = dispenser.tileDispenser;
        } else if (screen instanceof GuiEnchantment enchantment) {
            return enchantment.field_147079_H == null ? I18n.format("container.enchant") : enchantment.field_147079_H;
        } else if (screen instanceof GuiFurnace furnace) {
            inventory = furnace.tileFurnace;
        } else if (screen instanceof GuiHopper hopper) {
            inventory = hopper.field_147083_w;
        }
        if (inventory == null) {
            return null;
        }
        return inventory.hasCustomInventoryName() ? inventory.getInventoryName() : I18n.format(inventory.getInventoryName());
    }
}
