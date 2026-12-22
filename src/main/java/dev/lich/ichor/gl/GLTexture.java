package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Image;

import static dev.lich.ichor.gl.GLC.*;

/**
 * An OpenGL texture name and what OpenGL keeps for it: the size of each level the game defined, the base
 * format, the sampling parameters, and the Vulkan image the levels live in. The image is made (or remade)
 * when the levels' sizes change; the renderer owns it.
 */
public final class GLTexture {
    public static final int MAX_LEVELS = 16;

    // Base formats, as the shaders number them.
    public static final int RGBA = 0;
    public static final int RGB = 1;
    public static final int ALPHA = 2;
    public static final int LUMINANCE = 3;
    public static final int LUMINANCE_ALPHA = 4;
    public static final int INTENSITY = 5;

    public final int id;
    public final int[] levelWidth = new int[MAX_LEVELS];
    public final int[] levelHeight = new int[MAX_LEVELS];
    /** The internal format the game gave each level, as OpenGL reports it back. */
    public final int[] levelFormat = new int[MAX_LEVELS];
    /** Bit {@code n}: level {@code n} was defined with glTexImage2D. */
    public int definedLevels;
    public int baseFormat = RGBA;

    public int minFilter = GL_NEAREST_MIPMAP_LINEAR;
    public int magFilter = GL_LINEAR;
    public int wrapS = GL_REPEAT;
    public int wrapT = GL_REPEAT;
    public int baseLevel;
    public int maxLevel = 1000;
    public float minLod = -1000f;
    public float maxLod = 1000f;
    public float lodBias;
    public float anisotropy = 1f;

    /** The atlas's animated sprites, if it's an atlas with any ({@link AnimatedSprites}). */
    Object animated;
    /** The levels, or {@code null} until level 0 has a size. */
    public Image image;
    /** The sampler state changed since the renderer last made a descriptor for this texture. */
    public boolean samplerDirty = true;
    /** {@code Renderer.samplerSettings} when this texture's sampler was last chosen. */
    public int samplerSettings = -1;
    /** The renderer's descriptor set for {@link #image} with the current sampler, and the image it was made for. */
    public long descriptor;
    public Image descriptorImage;
    /**
     * The renderer's descriptor sets for {@link #descriptorImage}, one per sampler the texture was drawn with, and the
     * pools they came from: the game switches a texture's filtering back and forth every frame (the block atlas
     * around the cutout layer and held items), and each switch would otherwise make a set.
     */
    public static final int DESCRIPTORS = 4;
    public final long[] descriptorSamplers = new long[DESCRIPTORS];
    public final long[] descriptorSets = new long[DESCRIPTORS];
    public final long[] descriptorPools = new long[DESCRIPTORS];
    public int descriptors;

    public GLTexture(int id) {
        this.id = id;
    }

    /** How many levels from 0 have the sizes a full mip chain would have, stopping at {@link #maxLevel}. */
    public int completeLevels() {
        if ((definedLevels & 1) == 0 || levelWidth[0] <= 0 || levelHeight[0] <= 0) {
            return 0;
        }
        int levels = 1;
        int last = Math.min(maxLevel, MAX_LEVELS - 1);
        while (levels <= last && (definedLevels & (1 << levels)) != 0
                && levelWidth[levels] == Math.max(1, levelWidth[0] >> levels)
                && levelHeight[levels] == Math.max(1, levelHeight[0] >> levels)) {
            levels++;
        }
        return levels;
    }

    public boolean mipmapped() {
        return minFilter != GL_NEAREST && minFilter != GL_LINEAR;
    }

    /** The base format OpenGL derives from an internal format. */
    public static int baseFormat(int internalFormat) {
        return switch (internalFormat) {
            case 3, GL_RGB, GL_RGB8, 0x8C41 /* SRGB8 */, 0x8C40 /* SRGB */, 0x8050 /* RGB4 */ -> RGB;
            case GL_ALPHA, GL_ALPHA8 -> ALPHA;
            case 1, GL_LUMINANCE, GL_LUMINANCE8, GL_RED, GL_R8 -> LUMINANCE;
            case 2, GL_LUMINANCE_ALPHA, GL_LUMINANCE8_ALPHA8 -> LUMINANCE_ALPHA;
            case GL_INTENSITY, GL_INTENSITY8 -> INTENSITY;
            default -> RGBA;
        };
    }
}
