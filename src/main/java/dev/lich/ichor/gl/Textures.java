package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Image;
import dev.lich.ichor.vk.Renderer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static dev.lich.ichor.gl.GLC.*;
import static org.lwjgl.system.MemoryUtil.*;

/**
 * Texture names, their levels and parameters, and pixel transfer: the game's pixels (in any of the formats it
 * uses, with the pixel store's row length, skips and alignment) are converted to RGBA8 on their way to an
 * image, and back for glGetTexImage and glReadPixels.
 */
final class Textures {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final Set<String> REPORTED = new HashSet<>();

    private static GLTexture[] textures = new GLTexture[4096];
    /** GL_PROXY_TEXTURE_2D: only sizes, to ask whether a texture of them would fit. */
    private static final GLTexture proxy = new GLTexture(-1);
    private static int nextId = 1;

    static int unpackRowLength;
    static int unpackSkipRows;
    static int unpackSkipPixels;
    static int unpackAlignment = 4;
    static int packRowLength;
    static int packSkipRows;
    static int packSkipPixels;
    static int packAlignment = 4;

    private Textures() {
    }

    static int gen() {
        while (nextId < textures.length && textures[nextId] != null) {
            nextId++;
        }
        int id = nextId++;
        get(id);
        return id;
    }

    /** The texture named {@code id}, made if the name is new (binding an unused name makes it, as in OpenGL). */
    static GLTexture get(int id) {
        if (id >= textures.length) {
            textures = Arrays.copyOf(textures, Math.max(textures.length * 2, id + 1));
        }
        GLTexture texture = textures[id];
        if (texture == null) {
            texture = new GLTexture(id);
            textures[id] = texture;
        }
        return texture;
    }

    static boolean exists(int id) {
        return id > 0 && id < textures.length && textures[id] != null;
    }

    static void delete(int id) {
        if (!exists(id)) {
            return;
        }
        GLTexture texture = textures[id];
        textures[id] = null;
        SpriteFrames.drop(id);
        Framebuffers.textureDeleted(texture);
        nextId = Math.min(nextId, id);
        State s = GL.state;
        for (int unit = 0; unit < State.UNITS; unit++) {
            if (s.boundTexture[unit] == texture) {
                s.boundTexture[unit] = null;
                s.uniformDirty = true;
            }
        }
        Renderer renderer = GL.renderer;
        if (renderer != null) {
            renderer.releaseTextureSets(texture);
            if (texture.image != null) {
                renderer.destroyLater(texture.image);
                texture.image = null;
            }
        }
    }

    /** The texture bound to {@code target} on the active unit; only 2D textures exist here. */
    static GLTexture bound(int target) {
        if (target == GL_PROXY_TEXTURE_2D) {
            return proxy;
        }
        if (target != GL_TEXTURE_2D) {
            return null;
        }
        State s = GL.state;
        GLTexture texture = s.boundTexture[s.activeTexture];
        if (texture == null) {
            // Texture 0, the default texture: a real object in OpenGL.
            texture = get(0);
        }
        return texture;
    }

    static void bind(int target, int id) {
        if (target != GL_TEXTURE_2D) {
            return;
        }
        State s = GL.state;
        GLTexture texture = get(id);
        if (s.boundTexture[s.activeTexture] != texture) {
            s.boundTexture[s.activeTexture] = texture;
            s.uniformDirty = true;
        }
    }

    // ------------------------------------------------------------------------------------------------ parameters

    static void parameter(int target, int name, float value) {
        GLTexture t = bound(target);
        if (t == null) {
            return;
        }
        int i = (int) value;
        // Only a change makes the renderer look for another sampler: the game sets the same filters again and again.
        boolean changed = switch (name) {
            case GL_TEXTURE_MIN_FILTER -> t.minFilter != (t.minFilter = i);
            case GL_TEXTURE_MAG_FILTER -> t.magFilter != (t.magFilter = i);
            case GL_TEXTURE_WRAP_S -> t.wrapS != (t.wrapS = i);
            case GL_TEXTURE_WRAP_T -> t.wrapT != (t.wrapT = i);
            case GL_TEXTURE_BASE_LEVEL -> t.baseLevel != (t.baseLevel = i);
            case GL_TEXTURE_MAX_LEVEL -> t.maxLevel != (t.maxLevel = i);
            case GL_TEXTURE_MIN_LOD -> t.minLod != (t.minLod = value);
            case GL_TEXTURE_MAX_LOD -> t.maxLod != (t.maxLod = value);
            case GL_TEXTURE_LOD_BIAS -> t.lodBias != (t.lodBias = value);
            case GL_TEXTURE_MAX_ANISOTROPY -> t.anisotropy != (t.anisotropy = value);
            default -> false;
        };
        if (changed) {
            t.samplerDirty = true;
        }
    }

    static float getParameter(int target, int name) {
        GLTexture t = bound(target);
        if (t == null) {
            return 0;
        }
        return switch (name) {
            case GL_TEXTURE_MIN_FILTER -> t.minFilter;
            case GL_TEXTURE_MAG_FILTER -> t.magFilter;
            case GL_TEXTURE_WRAP_S -> t.wrapS;
            case GL_TEXTURE_WRAP_T -> t.wrapT;
            case GL_TEXTURE_BASE_LEVEL -> t.baseLevel;
            case GL_TEXTURE_MAX_LEVEL -> t.maxLevel;
            case GL_TEXTURE_MIN_LOD -> t.minLod;
            case GL_TEXTURE_MAX_LOD -> t.maxLod;
            case GL_TEXTURE_LOD_BIAS -> t.lodBias;
            case GL_TEXTURE_MAX_ANISOTROPY -> t.anisotropy;
            default -> 0;
        };
    }

    static int getLevelParameter(int target, int level, int name) {
        GLTexture t = bound(target);
        if (t == null || level < 0 || level >= GLTexture.MAX_LEVELS || (t.definedLevels & (1 << level)) == 0) {
            return name == GL_TEXTURE_INTERNAL_FORMAT ? 1 : 0;
        }
        return switch (name) {
            case GL_TEXTURE_WIDTH -> t.levelWidth[level];
            case GL_TEXTURE_HEIGHT -> t.levelHeight[level];
            case GL_TEXTURE_INTERNAL_FORMAT -> t.levelFormat[level];
            default -> 0;
        };
    }

    // ------------------------------------------------------------------------------------------------ images

    /** The image for the texture's levels, made or remade when it's missing, too small or of the wrong size. */
    private static Image ensureImage(GLTexture t, int level) {
        Renderer renderer = GL.renderer;
        if (renderer == null || (t.definedLevels & 1) == 0) {
            return null;
        }
        int width = t.levelWidth[0];
        int height = t.levelHeight[0];
        if (width <= 0 || height <= 0) {
            return null;
        }
        int chain = 32 - Integer.numberOfLeadingZeros(Math.max(width, height));
        int wanted = Math.max(t.completeLevels(), level + 1);
        if (t.maxLevel < 1000) {
            // The game said how many levels it will define (it does so before defining them).
            wanted = Math.max(wanted, t.maxLevel + 1);
        }
        wanted = Math.min(Math.min(wanted, chain), GLTexture.MAX_LEVELS);
        Image old = t.image;
        if (old != null && old.width == width && old.height == height && old.levels >= wanted) {
            return old;
        }
        Image created = renderer.createTexture(width, height, wanted, 0f);
        if (old != null) {
            if (old.width == width && old.height == height) {
                renderer.copyLevels(old, created);
            }
            renderer.destroyLater(old);
        }
        t.image = created;
        GL.state.uniformDirty = true;
        return created;
    }

    static void texImage2D(int target, int level, int internalFormat, int width, int height, int format, int type, long pixels) {
        GLTexture t = bound(target);
        if (t == null || level < 0 || level >= GLTexture.MAX_LEVELS || width < 0 || height < 0) {
            return;
        }
        if (t == proxy) {
            int max = GL.renderer == null ? 16384 : GL.renderer.gpu.maxTextureSize;
            boolean fits = width <= max && height <= max;
            t.levelWidth[level] = fits ? width : 0;
            t.levelHeight[level] = fits ? height : 0;
            t.levelFormat[level] = fits ? internalFormat : 0;
            t.definedLevels |= 1 << level;
            return;
        }
        t.levelWidth[level] = width;
        t.levelHeight[level] = height;
        t.levelFormat[level] = internalFormat;
        t.definedLevels |= 1 << level;
        if (level == 0) {
            int base = GLTexture.baseFormat(internalFormat);
            if (base != t.baseFormat) {
                t.baseFormat = base;
                GL.state.uniformDirty = true;
            }
        }
        if (width == 0 || height == 0) {
            return;
        }
        if (level > 0 && (width != Math.max(1, t.levelWidth[0] >> level) || height != Math.max(1, t.levelHeight[0] >> level))) {
            return;
        }
        Image image = ensureImage(t, level);
        if (image != null && pixels != 0) {
            upload(t, image, level, 0, 0, width, height, format, type, pixels);
        }
    }

    static void texSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type, long pixels) {
        GLTexture t = bound(target);
        if (t == null || pixels == 0 || width <= 0 || height <= 0 || level < 0 || level >= GLTexture.MAX_LEVELS) {
            return;
        }
        Image image = ensureImage(t, level);
        if (image == null || level >= image.levels) {
            return;
        }
        int levelWidth = Math.max(1, image.width >> level);
        int levelHeight = Math.max(1, image.height >> level);
        if (x < 0 || y < 0 || x + width > levelWidth || y + height > levelHeight) {
            return;
        }
        upload(t, image, level, x, y, width, height, format, type, pixels);
    }

    static void copyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height) {
        texImage2D(target, level, internalFormat, width, height, GL_RGBA, GL_UNSIGNED_BYTE, 0);
        copyTexSubImage2D(target, level, 0, 0, x, y, width, height);
    }

    static void copyTexSubImage2D(int target, int level, int dx, int dy, int x, int y, int width, int height) {
        GLTexture t = bound(target);
        Renderer renderer = GL.renderer;
        if (t == null || renderer == null) {
            return;
        }
        Image image = ensureImage(t, level);
        if (image != null && level < image.levels) {
            renderer.copyFramebufferToTexture(image, level, dx, dy, x, y, width, height);
        }
    }

    private static void upload(GLTexture t, Image image, int level, int x, int y, int width, int height, int format, int type, long pixels) {
        Renderer renderer = GL.renderer;
        int bpp = bytesPerPixel(format, type);
        if (bpp == 0) {
            report("texture upload as format 0x" + Integer.toHexString(format) + ", type 0x" + Integer.toHexString(type));
            return;
        }
        int rowLength = unpackRowLength > 0 ? unpackRowLength : width;
        long rowStride = align((long) rowLength * bpp, unpackAlignment);
        long source = pixels + unpackSkipRows * rowStride + (long) unpackSkipPixels * bpp;
        long target = renderer.stage((long) width * height * 4);
        convertIn(source, rowStride, width, height, format, type, t.baseFormat, target);
        renderer.copyStaged(image, level, x, y, width, height);
    }

    /** Source pixels to RGBA8 as the texture's base format sees them. */
    private static void convertIn(long source, long rowStride, int width, int height, int format, int type, int base, long target) {
        boolean bgraInts = format == GL_BGRA && (type == GL_UNSIGNED_INT_8_8_8_8_REV || type == GL_UNSIGNED_BYTE);
        boolean rgbaBytes = format == GL_RGBA && (type == GL_UNSIGNED_BYTE || type == GL_UNSIGNED_INT_8_8_8_8_REV);
        if (base == GLTexture.RGBA && rgbaBytes) {
            for (int row = 0; row < height; row++) {
                memCopy(source + row * rowStride, target + (long) row * width * 4, (long) width * 4);
            }
            return;
        }
        if (base == GLTexture.RGBA && bgraInts) {
            // The game's usual path: ARGB ints. In memory B, G, R, A; wanted R, G, B, A.
            for (int row = 0; row < height; row++) {
                long from = source + row * rowStride;
                long to = target + (long) row * width * 4;
                for (int i = 0; i < width; i++) {
                    int v = memGetInt(from + 4L * i);
                    memPutInt(to + 4L * i, (v & 0xFF00FF00) | ((v >> 16) & 0xFF) | ((v & 0xFF) << 16));
                }
            }
            return;
        }
        int bpp = bytesPerPixel(format, type);
        for (int row = 0; row < height; row++) {
            long from = source + row * rowStride;
            long to = target + (long) row * width * 4;
            for (int i = 0; i < width; i++) {
                long p = from + (long) i * bpp;
                int b0 = memGetByte(p) & 0xFF;
                int b1 = bpp > 1 ? memGetByte(p + 1) & 0xFF : 0;
                int b2 = bpp > 2 ? memGetByte(p + 2) & 0xFF : 0;
                int b3 = bpp > 3 ? memGetByte(p + 3) & 0xFF : 0;
                int r;
                int g;
                int b;
                int a;
                switch (format) {
                    case GL_RGBA -> {
                        if (type == GL_UNSIGNED_INT_8_8_8_8) {
                            r = b3; g = b2; b = b1; a = b0;
                        } else {
                            r = b0; g = b1; b = b2; a = b3;
                        }
                    }
                    case GL_BGRA -> {
                        if (type == GL_UNSIGNED_INT_8_8_8_8) {
                            r = b1; g = b2; b = b3; a = b0;
                        } else {
                            r = b2; g = b1; b = b0; a = b3;
                        }
                    }
                    case GL_RGB -> {
                        r = b0; g = b1; b = b2; a = 255;
                    }
                    case GL_BGR -> {
                        r = b2; g = b1; b = b0; a = 255;
                    }
                    case GL_ALPHA -> {
                        r = 0; g = 0; b = 0; a = b0;
                    }
                    case GL_LUMINANCE_ALPHA -> {
                        r = b0; g = b0; b = b0; a = b1;
                    }
                    default -> {
                        r = b0; g = b0; b = b0; a = 255;
                    }
                }
                int out = switch (base) {
                    case GLTexture.RGB -> r | g << 8 | b << 16 | 0xFF000000;
                    case GLTexture.ALPHA -> 0x00FFFFFF | a << 24;
                    case GLTexture.LUMINANCE -> r | r << 8 | r << 16 | 0xFF000000;
                    case GLTexture.LUMINANCE_ALPHA -> r | r << 8 | r << 16 | a << 24;
                    case GLTexture.INTENSITY -> r | r << 8 | r << 16 | r << 24;
                    default -> r | g << 8 | b << 16 | a << 24;
                };
                memPutInt(to + 4L * i, out);
            }
        }
    }

    /** RGBA8 pixels (rows in order {@code flip} or not) to the format the game asked for, by the pack state. */
    private static void convertOut(long source, int width, int height, boolean flip, int format, int type, long target) {
        int bpp = bytesPerPixel(format, type);
        if (bpp == 0) {
            report("pixel read back as format 0x" + Integer.toHexString(format) + ", type 0x" + Integer.toHexString(type));
            return;
        }
        int rowLength = packRowLength > 0 ? packRowLength : width;
        long rowStride = align((long) rowLength * bpp, packAlignment);
        long start = target + packSkipRows * rowStride + (long) packSkipPixels * bpp;
        for (int row = 0; row < height; row++) {
            long from = source + (long) (flip ? height - 1 - row : row) * width * 4;
            long to = start + row * rowStride;
            for (int i = 0; i < width; i++) {
                int v = memGetInt(from + 4L * i);
                int r = v & 0xFF;
                int g = (v >> 8) & 0xFF;
                int b = (v >> 16) & 0xFF;
                int a = (v >>> 24);
                long p = to + (long) i * bpp;
                switch (format) {
                    case GL_RGBA -> {
                        if (type == GL_UNSIGNED_INT_8_8_8_8) {
                            memPutInt(p, a | b << 8 | g << 16 | r << 24);
                        } else {
                            memPutInt(p, v);
                        }
                    }
                    case GL_BGRA -> {
                        if (type == GL_UNSIGNED_INT_8_8_8_8) {
                            memPutInt(p, a | r << 8 | g << 16 | b << 24);
                        } else {
                            memPutInt(p, b | g << 8 | r << 16 | a << 24);
                        }
                    }
                    case GL_RGB -> {
                        memPutByte(p, (byte) r);
                        memPutByte(p + 1, (byte) g);
                        memPutByte(p + 2, (byte) b);
                    }
                    case GL_BGR -> {
                        memPutByte(p, (byte) b);
                        memPutByte(p + 1, (byte) g);
                        memPutByte(p + 2, (byte) r);
                    }
                    case GL_ALPHA -> memPutByte(p, (byte) a);
                    case GL_LUMINANCE_ALPHA -> {
                        memPutByte(p, (byte) r);
                        memPutByte(p + 1, (byte) a);
                    }
                    default -> memPutByte(p, (byte) r);
                }
            }
        }
    }

    static void getTexImage(int target, int level, int format, int type, long pixels) {
        GLTexture t = bound(target);
        Renderer renderer = GL.renderer;
        if (t == null || renderer == null || pixels == 0 || t.image == null || level < 0 || level >= t.image.levels) {
            return;
        }
        int width = Math.max(1, t.image.width >> level);
        int height = Math.max(1, t.image.height >> level);
        long scratch = nmemAlloc((long) width * height * 4);
        try {
            renderer.readTexture(t.image, level, scratch);
            convertOut(scratch, width, height, false, format, type, pixels);
        } finally {
            nmemFree(scratch);
        }
    }

    /** glReadPixels: OpenGL's rows go bottom up, the window's image's top down. */
    static void readPixels(int x, int y, int width, int height, int format, int type, long pixels) {
        Renderer renderer = GL.renderer;
        if (renderer == null || pixels == 0 || width <= 0 || height <= 0) {
            return;
        }
        long scratch = nmemCalloc((long) width * height, 4);
        try {
            boolean upright = renderer.targetUpright();
            renderer.readFramebuffer(x, upright ? y : renderer.targetHeight() - y - height, width, height, scratch);
            convertOut(scratch, width, height, !upright, format, type, pixels);
        } finally {
            nmemFree(scratch);
        }
    }

    /** GLU's error codes. */
    private static final int GLU_INVALID_ENUM = 100900, GLU_INVALID_VALUE = 100901;

    /**
     * GLU's {@code gluBuild2DMipmaps}, as LWJGL 2's {@code MipMap} does it: the image scaled to the nearest power of
     * two (no larger than the largest texture), then every level down to 1x1 a box-filtered half of the one before,
     * each uploaded as {@code glTexImage2D} would. LWJGL's own makes those OpenGL calls itself, out of the redirect's
     * reach (a real call without a context ends the JVM). A byte per channel only, which is what mods pass; any other
     * type is {@code GLU_INVALID_ENUM}, as GLU answers for a type it doesn't know.
     */
    static int build2DMipmaps(int target, int internalFormat, int width, int height, int format, int type, long pixels) {
        if (width < 1 || height < 1) {
            return GLU_INVALID_VALUE;
        }
        int bpp = bytesPerPixel(format, type);
        if (bpp == 0 || pixels == 0) {
            report("gluBuild2DMipmaps of format 0x" + Integer.toHexString(format) + ", type 0x" + Integer.toHexString(type));
            return GLU_INVALID_ENUM;
        }
        int max = GL.glGetInteger(GL_MAX_TEXTURE_SIZE);
        int w = Math.min(nearestPower(width), max);
        int h = Math.min(nearestPower(height), max);
        // The image as the unpack state lays it out, then tightly packed from here on.
        byte[] image = new byte[width * height * bpp];
        int rowLength = unpackRowLength > 0 ? unpackRowLength : width;
        long stride = align((long) rowLength * bpp, unpackAlignment);
        long source = pixels + unpackSkipRows * stride + (long) unpackSkipPixels * bpp;
        for (int y = 0; y < height; y++) {
            memByteBuffer(source + y * stride, width * bpp).get(image, y * width * bpp, width * bpp);
        }
        if (w != width || h != height) {
            image = boxScale(image, width, height, w, h, bpp);
        }
        int rowLengthWas = unpackRowLength, skipRowsWas = unpackSkipRows, skipPixelsWas = unpackSkipPixels;
        int alignmentWas = unpackAlignment;
        unpackRowLength = 0;
        unpackSkipRows = 0;
        unpackSkipPixels = 0;
        unpackAlignment = 1;
        ByteBuffer buffer = memAlloc(image.length);
        try {
            for (int level = 0; ; level++) {
                buffer.clear().put(image, 0, w * h * bpp);
                texImage2D(target, level, internalFormat, w, h, format, type, memAddress0(buffer));
                if (w == 1 && h == 1) {
                    break;
                }
                int halfW = Math.max(1, w >> 1);
                int halfH = Math.max(1, h >> 1);
                image = boxScale(image, w, h, halfW, halfH, bpp);
                w = halfW;
                h = halfH;
            }
        } finally {
            memFree(buffer);
            unpackRowLength = rowLengthWas;
            unpackSkipRows = skipRowsWas;
            unpackSkipPixels = skipPixelsWas;
            unpackAlignment = alignmentWas;
        }
        return 0;
    }

    /** GLU's rounding of a size to a power of two: the nearer one, 3 going up to 4 (LWJGL's {@code nearestPower}). */
    private static int nearestPower(int value) {
        int power = 1;
        while (value > 1) {
            if (value == 3) {
                return power << 2;
            }
            value >>= 1;
            power <<= 1;
        }
        return power;
    }

    /** Each pixel of the result the average of the source pixels it covers (at least one), channel by channel. */
    private static byte[] boxScale(byte[] source, int width, int height, int toWidth, int toHeight, int bpp) {
        byte[] out = new byte[toWidth * toHeight * bpp];
        for (int y = 0; y < toHeight; y++) {
            int y0 = (int) ((long) y * height / toHeight);
            int y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * height / toHeight));
            for (int x = 0; x < toWidth; x++) {
                int x0 = (int) ((long) x * width / toWidth);
                int x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * width / toWidth));
                int count = (y1 - y0) * (x1 - x0);
                for (int c = 0; c < bpp; c++) {
                    int sum = 0;
                    for (int sy = y0; sy < y1; sy++) {
                        for (int sx = x0; sx < x1; sx++) {
                            sum += source[(sy * width + sx) * bpp + c] & 0xFF;
                        }
                    }
                    out[(y * toWidth + x) * bpp + c] = (byte) ((sum + count / 2) / count);
                }
            }
        }
        return out;
    }

    private static int bytesPerPixel(int format, int type) {
        if (type == GL_UNSIGNED_INT_8_8_8_8 || type == GL_UNSIGNED_INT_8_8_8_8_REV) {
            return format == GL_RGBA || format == GL_BGRA ? 4 : 0;
        }
        if (type != GL_UNSIGNED_BYTE && type != GL_BYTE) {
            return 0;
        }
        return switch (format) {
            case GL_RGBA, GL_BGRA -> 4;
            case GL_RGB, GL_BGR -> 3;
            case GL_LUMINANCE_ALPHA, GL_RG -> 2;
            case GL_ALPHA, GL_LUMINANCE, GL_RED, GL_INTENSITY, GL_GREEN, GL_BLUE -> 1;
            default -> 0;
        };
    }

    private static long align(long value, int alignment) {
        int a = Math.max(1, alignment);
        return (value + a - 1) / a * a;
    }

    static void report(String what) {
        if (REPORTED.add(what)) {
            LOG.warn("Ichor: unsupported {}", what);
        }
    }

    /** For pointers the game passes as buffers. */
    static long address(java.nio.Buffer buffer) {
        return buffer == null ? 0 : MemoryUtil.memAddress0(buffer) + (long) buffer.position() * elementSize(buffer);
    }

    private static int elementSize(java.nio.Buffer buffer) {
        if (buffer instanceof java.nio.ByteBuffer) {
            return 1;
        }
        if (buffer instanceof java.nio.ShortBuffer || buffer instanceof java.nio.CharBuffer) {
            return 2;
        }
        if (buffer instanceof java.nio.LongBuffer || buffer instanceof java.nio.DoubleBuffer) {
            return 8;
        }
        return 4;
    }
}
