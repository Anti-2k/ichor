accessWidener v2 named
accessible field net/minecraft/nbt/NBTTagList tagList Ljava/util/List;
# The cloud cache (dev.lich.ichor.v1_7_10.Clouds) draws in RenderGlobal's place; the video settings (gui.Screens)
# open with the parent of the game's screen.
accessible field net/minecraft/client/renderer/RenderGlobal cloudTickCounter I
accessible field net/minecraft/client/renderer/RenderGlobal renderEngine Lnet/minecraft/client/renderer/texture/TextureManager;
accessible field net/minecraft/client/renderer/RenderGlobal theWorld Lnet/minecraft/client/multiplayer/WorldClient;
accessible field net/minecraft/client/renderer/RenderGlobal locationCloudsPng Lnet/minecraft/util/ResourceLocation;
accessible field net/minecraft/client/gui/GuiVideoSettings parentGuiScreen Lnet/minecraft/client/gui/GuiScreen;
# Draws.discard ends a Tessellator shape without drawing it.
accessible field net/minecraft/client/renderer/Tessellator isDrawing Z
accessible method net/minecraft/client/renderer/Tessellator reset ()V
# The chunk builder (chunk.ChunkBuilder) does WorldRenderer.updateRenderer's work on worker threads and the main thread.
accessible method net/minecraft/client/renderer/WorldRenderer preRenderBlocks (I)V
accessible method net/minecraft/client/renderer/WorldRenderer postRenderBlocks (ILnet/minecraft/entity/EntityLivingBase;)V
accessible field net/minecraft/client/renderer/WorldRenderer vertexState Lnet/minecraft/client/shader/TesselatorVertexState;
accessible field net/minecraft/client/renderer/WorldRenderer isInitialized Z
accessible field net/minecraft/client/renderer/WorldRenderer tileEntities Ljava/util/List;
accessible field net/minecraft/client/renderer/WorldRenderer bytesDrawn I
accessible method net/minecraft/client/renderer/Tessellator <init> (I)V
accessible field net/minecraft/client/renderer/Tessellator rawBuffer [I
accessible field net/minecraft/client/renderer/Tessellator rawBufferIndex I
accessible field net/minecraft/client/renderer/Tessellator vertexCount I
accessible field net/minecraft/client/renderer/Tessellator hasTexture Z
accessible field net/minecraft/client/renderer/Tessellator hasBrightness Z
accessible field net/minecraft/client/renderer/Tessellator hasNormals Z
accessible field net/minecraft/client/renderer/Tessellator hasColor Z
# Panes give iron bars OptiFine's texture coordinates from where their vertices are in the block.
accessible field net/minecraft/client/renderer/Tessellator xOffset D
accessible field net/minecraft/client/renderer/Tessellator zOffset D
accessible field net/minecraft/block/Block isBlockContainer Z
# Chunk builder threads keep their own bounds of each block (chunk.BlockBounds), and read and write the block's fields
# on every other thread.
accessible field net/minecraft/block/Block minX D
accessible field net/minecraft/block/Block minY D
accessible field net/minecraft/block/Block minZ D
accessible field net/minecraft/block/Block maxX D
accessible field net/minecraft/block/Block maxY D
accessible field net/minecraft/block/Block maxZ D
# chunk.SectionCopy, a ChunkCache, copies the blocks around a section from the cache's chunks.
accessible field net/minecraft/world/ChunkCache chunkX I
accessible field net/minecraft/world/ChunkCache chunkZ I
accessible field net/minecraft/world/ChunkCache chunkArray [[Lnet/minecraft/world/chunk/Chunk;
# Better Grass (BetterGrass) tints a side in the colours the standard block renderers are about to draw it with.
accessible field net/minecraft/client/renderer/RenderBlocks enableAO Z
accessible field net/minecraft/client/renderer/RenderBlocks colorRedTopLeft F
accessible field net/minecraft/client/renderer/RenderBlocks colorRedBottomLeft F
accessible field net/minecraft/client/renderer/RenderBlocks colorRedBottomRight F
accessible field net/minecraft/client/renderer/RenderBlocks colorRedTopRight F
accessible field net/minecraft/client/renderer/RenderBlocks colorGreenTopLeft F
accessible field net/minecraft/client/renderer/RenderBlocks colorGreenBottomLeft F
accessible field net/minecraft/client/renderer/RenderBlocks colorGreenBottomRight F
accessible field net/minecraft/client/renderer/RenderBlocks colorGreenTopRight F
accessible field net/minecraft/client/renderer/RenderBlocks colorBlueTopLeft F
accessible field net/minecraft/client/renderer/RenderBlocks colorBlueBottomLeft F
accessible field net/minecraft/client/renderer/RenderBlocks colorBlueBottomRight F
accessible field net/minecraft/client/renderer/RenderBlocks colorBlueTopRight F
# Occlusion culling (chunk.Culling) finds the sections to draw and draws them in place of RenderGlobal's frustum test.
accessible field net/minecraft/client/renderer/RenderGlobal worldRenderers [Lnet/minecraft/client/renderer/WorldRenderer;
accessible field net/minecraft/client/renderer/RenderGlobal renderChunksWide I
accessible field net/minecraft/client/renderer/RenderGlobal renderChunksTall I
accessible field net/minecraft/client/renderer/RenderGlobal renderChunksDeep I
accessible field net/minecraft/client/renderer/RenderGlobal allRenderLists [Lnet/minecraft/client/renderer/RenderList;
accessible field net/minecraft/client/renderer/RenderGlobal renderersLoaded I
accessible field net/minecraft/client/renderer/RenderGlobal renderersBeingClipped I
accessible field net/minecraft/client/renderer/RenderGlobal renderersBeingRendered I
accessible field net/minecraft/client/renderer/RenderGlobal renderersSkippingRenderPass I
accessible field net/minecraft/client/renderer/culling/Frustrum clippingHelper Lnet/minecraft/client/renderer/culling/ClippingHelper;
accessible field net/minecraft/client/renderer/culling/Frustrum xPosition D
accessible field net/minecraft/client/renderer/culling/Frustrum yPosition D
accessible field net/minecraft/client/renderer/culling/Frustrum zPosition D
# Custom colours (pack.Colors) set the fonts' text colour codes.
accessible field net/minecraft/client/gui/FontRenderer colorCode [I
# OptiFine's resource-pack formats list folders of the packs (Packs).
accessible field net/minecraft/client/resources/AbstractResourcePack resourcePackFile Ljava/io/File;
# SpriteLoads starts the atlas' images at the locations TextureMap's loop opens.
accessible method net/minecraft/client/renderer/texture/TextureMap completeResourceLocation (Lnet/minecraft/util/ResourceLocation;I)Lnet/minecraft/util/ResourceLocation;
# Natural Textures (pack.Natural) find their sprites by name and turn faces as OptiFine 1.7.10 does.
accessible field net/minecraft/client/renderer/RenderBlocks uvRotateEast I
accessible field net/minecraft/client/renderer/RenderBlocks uvRotateWest I
accessible field net/minecraft/client/renderer/RenderBlocks uvRotateSouth I
accessible field net/minecraft/client/renderer/RenderBlocks uvRotateNorth I
accessible field net/minecraft/client/renderer/RenderBlocks uvRotateTop I
accessible field net/minecraft/client/renderer/RenderBlocks uvRotateBottom I
accessible field net/minecraft/client/renderer/RenderBlocks flipTexture Z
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
# Custom GUIs (pack.Guis) read the open container's name.
accessible field net/minecraft/client/gui/inventory/GuiBeacon tileBeacon Lnet/minecraft/tileentity/TileEntityBeacon;
accessible field net/minecraft/client/gui/inventory/GuiBrewingStand tileBrewingStand Lnet/minecraft/tileentity/TileEntityBrewingStand;
accessible field net/minecraft/client/gui/inventory/GuiChest lowerChestInventory Lnet/minecraft/inventory/IInventory;
accessible field net/minecraft/client/gui/GuiEnchantment field_147079_H Ljava/lang/String;
accessible field net/minecraft/client/gui/inventory/GuiFurnace tileFurnace Lnet/minecraft/tileentity/TileEntityFurnace;
accessible field net/minecraft/client/gui/GuiHopper field_147083_w Lnet/minecraft/inventory/IInventory;
# Maps in item frames drawn together (ItemFrames, patch.MapAtlas): the game's texture of a map and its colours.
accessible class net/minecraft/client/gui/MapItemRenderer$Instance
accessible method net/minecraft/client/gui/MapItemRenderer func_148248_b (Lnet/minecraft/world/storage/MapData;)Lnet/minecraft/client/gui/MapItemRenderer$Instance;
accessible field net/minecraft/client/gui/MapItemRenderer$Instance field_148241_e [I
# Shader packs' shadow map (Shadows) is drawn from the sections and block entities the light reaches.
accessible field net/minecraft/client/renderer/WorldRenderer glRenderList I
# Shader packs (ShaderPacks) are told how strong night vision is.
accessible method net/minecraft/client/renderer/EntityRenderer getNightVisionBrightness (Lnet/minecraft/entity/player/EntityPlayer;F)F
# Shader packs (ShaderTextures) get the resource packs' normal and specular maps of each texture.
accessible field net/minecraft/client/renderer/texture/TextureManager mapTextureObjects Ljava/util/Map;
accessible field net/minecraft/client/renderer/texture/TextureAtlasSprite useAnisotropicFiltering Z
accessible field net/minecraft/client/renderer/texture/TextureAtlasSprite width I
accessible field net/minecraft/client/renderer/texture/TextureAtlasSprite height I
