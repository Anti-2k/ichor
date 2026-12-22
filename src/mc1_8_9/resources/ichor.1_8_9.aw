accessWidener v2 named
# The cloud cache (dev.lich.ichor.v1_8_9.Clouds) draws in RenderGlobal's place; the video settings (gui.Screens)
# open with the parent of the game's screen.
accessible field net/minecraft/client/renderer/RenderGlobal cloudTickCounter I
accessible field net/minecraft/client/renderer/RenderGlobal renderEngine Lnet/minecraft/client/renderer/texture/TextureManager;
accessible field net/minecraft/client/renderer/RenderGlobal theWorld Lnet/minecraft/client/multiplayer/WorldClient;
accessible field net/minecraft/client/renderer/RenderGlobal locationCloudsPng Lnet/minecraft/util/ResourceLocation;
accessible field net/minecraft/client/gui/GuiVideoSettings parentGuiScreen Lnet/minecraft/client/gui/GuiScreen;
# The mod's mesher (chunk.Builds) checks its vertices against the game's in the chunk builder's buffer.
accessible field net/minecraft/client/renderer/WorldRenderer vertexCount I
mutable field net/minecraft/client/renderer/WorldRenderer vertexCount I
accessible field net/minecraft/client/renderer/WorldRenderer rawIntBuffer Ljava/nio/IntBuffer;
# It reads the section's blocks straight from the chunks of the section's RegionRenderCache.
accessible field net/minecraft/world/ChunkCache chunkArray [[Lnet/minecraft/world/chunk/Chunk;
accessible field net/minecraft/world/ChunkCache chunkX I
accessible field net/minecraft/world/ChunkCache chunkZ I
accessible field net/minecraft/world/ChunkCache worldObj Lnet/minecraft/world/World;
# Custom colours (pack.Colors) set the fonts' text colour codes and the map colours, and clear the potion colours the
# game has cached.
accessible field net/minecraft/client/gui/FontRenderer colorCode [I
accessible field net/minecraft/block/material/MapColor colorValue I
mutable field net/minecraft/block/material/MapColor colorValue I
accessible field net/minecraft/potion/PotionHelper DATAVALUE_COLORS Ljava/util/Map;
# OptiFine's resource-pack formats list folders of the packs (Packs).
accessible field net/minecraft/client/resources/AbstractResourcePack resourcePackFile Ljava/io/File;
# The loops over the sections drawn (Sections) find an entity's section in the frustum's grid.
accessible field net/minecraft/client/renderer/ViewFrustum countChunksX I
accessible field net/minecraft/client/renderer/ViewFrustum countChunksY I
accessible field net/minecraft/client/renderer/ViewFrustum countChunksZ I
# Connected textures' overlays (pack.Overlays) mark the section's layers they draw into as used.
accessible method net/minecraft/client/renderer/chunk/CompiledChunk setLayerUsed (Lnet/minecraft/util/EnumWorldBlockLayer;)V
# SpriteLoads starts the atlas' images at the locations TextureMap's loop opens.
accessible method net/minecraft/client/renderer/texture/TextureMap completeResourceLocation (Lnet/minecraft/util/ResourceLocation;I)Lnet/minecraft/util/ResourceLocation;
# Sections.walkNeeded compares the frustum's matrix with the last walk's.
accessible field net/minecraft/client/renderer/culling/Frustum clippingHelper Lnet/minecraft/client/renderer/culling/ClippingHelper;
# Fog Culling (Sections) takes the view direction and the camera from the frustum.
accessible field net/minecraft/client/renderer/culling/Frustum xPosition D
accessible field net/minecraft/client/renderer/culling/Frustum yPosition D
accessible field net/minecraft/client/renderer/culling/Frustum zPosition D
# Random entity textures (pack.RandomMobs) match villagers' careers.
accessible field net/minecraft/entity/passive/EntityVillager careerId I
# Natural Textures (pack.Natural) find their sprites by name.
accessible field net/minecraft/client/renderer/texture/TextureMap mapUploadedSprites Ljava/util/Map;
# Resource packs' HD fonts (pack.Fonts) draw and measure the game's text with OptiFine's fractional widths.
accessible field net/minecraft/client/gui/FontRenderer locationFontTexture Lnet/minecraft/util/ResourceLocation;
mutable field net/minecraft/client/gui/FontRenderer locationFontTexture Lnet/minecraft/util/ResourceLocation;
accessible field net/minecraft/client/gui/FontRenderer renderEngine Lnet/minecraft/client/renderer/texture/TextureManager;
accessible field net/minecraft/client/gui/FontRenderer charWidth [I
accessible field net/minecraft/client/gui/FontRenderer glyphWidth [B
accessible field net/minecraft/client/gui/FontRenderer posX F
accessible field net/minecraft/client/gui/FontRenderer posY F
accessible field net/minecraft/client/gui/FontRenderer unicodeFlag Z
accessible field net/minecraft/client/gui/FontRenderer red F
accessible field net/minecraft/client/gui/FontRenderer blue F
accessible field net/minecraft/client/gui/FontRenderer green F
accessible field net/minecraft/client/gui/FontRenderer alpha F
accessible field net/minecraft/client/gui/FontRenderer textColor I
accessible field net/minecraft/client/gui/FontRenderer randomStyle Z
accessible field net/minecraft/client/gui/FontRenderer boldStyle Z
accessible field net/minecraft/client/gui/FontRenderer italicStyle Z
accessible field net/minecraft/client/gui/FontRenderer underlineStyle Z
accessible field net/minecraft/client/gui/FontRenderer strikethroughStyle Z
accessible method net/minecraft/client/gui/FontRenderer renderUnicodeChar (CZ)F
# Emissive textures (pack.Emissive) draw an item's emissive quads as the game draws its quads.
accessible method net/minecraft/client/renderer/entity/RenderItem renderModel (Lnet/minecraft/client/resources/model/IBakedModel;I)V
accessible method net/minecraft/client/renderer/entity/RenderItem renderQuads (Lnet/minecraft/client/renderer/WorldRenderer;Ljava/util/List;ILnet/minecraft/item/ItemStack;)V
# Custom GUIs (pack.Guis) read the open container's name.
accessible field net/minecraft/client/gui/inventory/GuiBeacon tileBeacon Lnet/minecraft/inventory/IInventory;
accessible field net/minecraft/client/gui/inventory/GuiBrewingStand tileBrewingStand Lnet/minecraft/inventory/IInventory;
accessible field net/minecraft/client/gui/inventory/GuiChest lowerChestInventory Lnet/minecraft/inventory/IInventory;
accessible field net/minecraft/client/gui/GuiEnchantment field_175380_I Lnet/minecraft/world/IWorldNameable;
accessible field net/minecraft/client/gui/inventory/GuiFurnace tileFurnace Lnet/minecraft/inventory/IInventory;
accessible field net/minecraft/client/gui/GuiHopper hopperInventory Lnet/minecraft/inventory/IInventory;
# Custom entity models (pack.Cem) give the game's renderers their models, shadow sizes and textures, and put a pack
# part's texture back as GlStateManager has it bound.
accessible field net/minecraft/client/renderer/entity/RenderManager entityRenderMap Ljava/util/Map;
accessible field net/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher mapSpecialRenderers Ljava/util/Map;
accessible field net/minecraft/client/renderer/entity/Render shadowSize F
accessible field net/minecraft/client/renderer/entity/RendererLivingEntity mainModel Lnet/minecraft/client/model/ModelBase;
accessible field net/minecraft/client/renderer/entity/RendererLivingEntity layerRenderers Ljava/util/List;
accessible field net/minecraft/client/renderer/entity/RenderBiped modelBipedMain Lnet/minecraft/client/model/ModelBiped;
accessible field net/minecraft/client/Minecraft timer Lnet/minecraft/util/Timer;
accessible class net/minecraft/client/renderer/GlStateManager$TextureState
accessible field net/minecraft/client/renderer/GlStateManager textureState [Lnet/minecraft/client/renderer/GlStateManager$TextureState;
accessible field net/minecraft/client/renderer/GlStateManager activeTextureUnit I
accessible field net/minecraft/client/renderer/GlStateManager$TextureState textureName I
# Maps in item frames drawn together (ItemFrames, patch.MapAtlas): the game's texture of a map and its colours.
accessible class net/minecraft/client/gui/MapItemRenderer$Instance
accessible method net/minecraft/client/gui/MapItemRenderer getMapRendererInstance (Lnet/minecraft/world/storage/MapData;)Lnet/minecraft/client/gui/MapItemRenderer$Instance;
accessible field net/minecraft/client/gui/MapItemRenderer$Instance mapTextureData [I
# Shader packs' shadow map (Shadows) is drawn from the sections the light reaches, which are built for it too.
accessible field net/minecraft/client/renderer/RenderGlobal viewFrustum Lnet/minecraft/client/renderer/ViewFrustum;
accessible field net/minecraft/client/renderer/RenderGlobal renderContainer Lnet/minecraft/client/renderer/ChunkRenderContainer;
accessible field net/minecraft/client/renderer/RenderGlobal chunksToUpdate Ljava/util/Set;
accessible field net/minecraft/client/renderer/RenderGlobal renderDispatcher Lnet/minecraft/client/renderer/chunk/ChunkRenderDispatcher;
accessible method net/minecraft/client/renderer/RenderGlobal renderBlockLayer (Lnet/minecraft/util/EnumWorldBlockLayer;)V
# Shader packs (ShaderPacks) are told how strong night vision is.
accessible method net/minecraft/client/renderer/EntityRenderer getNightVisionBrightness (Lnet/minecraft/entity/EntityLivingBase;F)F
# Shader packs (ShaderTextures) get the resource packs' normal and specular maps of each texture.
accessible field net/minecraft/client/renderer/texture/TextureManager mapTextureObjects Ljava/util/Map;
