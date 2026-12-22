package dev.lich.ichor.shaderpack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A pack's texture in a raw format: {@code texture.composite.colortex5=lut.dat TEXTURE_3D RGBA8 32 32 32 RGBA
 * UNSIGNED_BYTE}, as OptiFine reads it, the words being glTexImage's. The texels are given as four numbers each,
 * whatever the format: normalized or floating ones in {@link #floats}, integers in {@link #ints}.
 *
 * @param path       within the pack's shaders folder
 * @param dimensions of the sampler: 1, 2 or 3
 * @param floats     null for an integer format
 * @param ints       null for another
 * @param unsigned   whether the integers are
 */
public record RawTexture(String path, int dimensions, int width, int height, int depth, float[] floats, int[] ints, boolean unsigned) {
    private static final int LARGEST = 1 << 26;

    /** Reads a pack's file. */
    public interface Reader {
        byte[] read(String path) throws IOException;
    }

    /** A raw texture from its line; throws with what's wrong with it. */
    public static RawTexture read(String line, Reader files) throws IOException {
        String[] words = line.trim().split("\\s+");
        if (words.length < 2) {
            throw new IOException("no type");
        }
        String path = words[0].startsWith("/") ? words[0].substring(1) : words[0];
        int dimensions = switch (words[1].toUpperCase(Locale.ROOT)) {
            case "TEXTURE_1D" -> 1;
            case "TEXTURE_2D", "TEXTURE_RECTANGLE" -> 2;
            case "TEXTURE_3D" -> 3;
            default -> throw new IOException("unknown type " + words[1]);
        };
        if (words.length != 5 + dimensions) {
            throw new IOException("not a path, a type, a format, " + dimensions + " sizes, a pixel format and a pixel type");
        }
        int[] size = {1, 1, 1};
        long texels = 1;
        for (int i = 0; i < dimensions; i++) {
            try {
                size[i] = Integer.parseInt(words[3 + i]);
            } catch (NumberFormatException e) {
                throw new IOException("no size: " + words[3 + i], e);
            }
            texels *= size[i];
            if (size[i] < 1 || texels > LARGEST) {
                throw new IOException("a size of " + size[i]);
            }
        }
        String internal = words[2].toUpperCase(Locale.ROOT);
        String format = words[3 + dimensions].toUpperCase(Locale.ROOT);
        String type = words[4 + dimensions].toUpperCase(Locale.ROOT);
        byte[] file = files.read(path);
        if (file == null) {
            throw new IOException("no such file");
        }
        return decode(path, dimensions, size, internal, format, type, file);
    }

    private static RawTexture decode(String path, int dimensions, int[] size, String internal, String format, String type, byte[] file)
            throws IOException {
        boolean integer = internal.endsWith("I");
        String order = format.replace("_INTEGER", "");
        int components = switch (order) {
            case "RED" -> 1;
            case "RG" -> 2;
            case "RGB", "BGR" -> 3;
            case "RGBA", "BGRA" -> 4;
            default -> throw new IOException("unknown pixel format " + format);
        };
        if (integer != format.endsWith("_INTEGER")) {
            throw new IOException("a pixel format of " + format + " for " + internal);
        }
        int[] packed = packed(type);
        if (packed != null && packed.length != components) {
            throw new IOException("a pixel type of " + type + " for " + format);
        }
        int bytes = packed != null ? Arrays.stream(packed).sum() / 8 : components * bytes(type);
        int row = size[0] * bytes;
        // OpenGL takes rows to begin at multiples of 4 bytes unless told otherwise; packs have them without gaps too.
        int aligned = (row + 3) & ~3;
        int rows = size[1] * size[2];
        int stride = file.length >= (long) aligned * (rows - 1) + row ? aligned : row;
        if (file.length < (long) stride * (rows - 1) + row) {
            throw new IOException(file.length + " bytes, not " + (long) row * rows);
        }
        int kept = internal.startsWith("RGBA") || internal.startsWith("RGB5_A1") || internal.startsWith("RGB10_A2") ? 4
                : internal.startsWith("RGB") || internal.startsWith("R3") || internal.startsWith("R11") ? 3 : internal.startsWith("RG") ? 2 : 1;
        boolean floating = internal.endsWith("F") || internal.equals("RGB9_E5");
        boolean signed = internal.endsWith("_SNORM");
        int texels = size[0] * rows;
        float[] floats = integer ? null : new float[texels * 4];
        int[] ints = integer ? new int[texels * 4] : null;
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        double[] value = new double[4];
        boolean swapped = order.startsWith("BGR");
        for (int i = 0; i < texels; i++) {
            int at = i / size[0] * stride + i % size[0] * bytes;
            for (int c = 0; c < 4; c++) {
                int to = swapped && c < 3 ? 2 - c : c;
                value[to] = c >= components ? c == 3 ? 1 : 0
                        : packed != null ? field(in, at, bytes, packed, c, type.endsWith("_REV"), integer)
                        : number(in, at + c * bytes(type), type, integer);
            }
            for (int c = 0; c < 4; c++) {
                double v = c < kept ? value[c] : c == 3 ? 1 : 0;
                if (integer) {
                    ints[i * 4 + c] = (int) (long) v;
                } else {
                    floats[i * 4 + c] = (float) (floating ? v : Math.clamp(v, signed ? -1 : 0, 1));
                }
            }
        }
        return new RawTexture(path, dimensions, size[0], size[1], size[2], floats, ints, internal.endsWith("UI"));
    }

    private static int bytes(String type) throws IOException {
        return switch (type) {
            case "BYTE", "UNSIGNED_BYTE" -> 1;
            case "SHORT", "UNSIGNED_SHORT", "HALF_FLOAT" -> 2;
            case "INT", "UNSIGNED_INT", "FLOAT" -> 4;
            default -> throw new IOException("unknown pixel type " + type);
        };
    }

    private static double number(ByteBuffer in, int at, String type, boolean integer) throws IOException {
        return switch (type) {
            case "BYTE" -> integer ? in.get(at) : Math.max(in.get(at) / 127.0, -1);
            case "UNSIGNED_BYTE" -> (in.get(at) & 0xFF) / (integer ? 1 : 255.0);
            case "SHORT" -> integer ? in.getShort(at) : Math.max(in.getShort(at) / 32767.0, -1);
            case "UNSIGNED_SHORT" -> (in.getShort(at) & 0xFFFF) / (integer ? 1 : 65535.0);
            case "INT" -> integer ? in.getInt(at) : Math.max(in.getInt(at) / 2147483647.0, -1);
            case "UNSIGNED_INT" -> (in.getInt(at) & 0xFFFFFFFFL) / (integer ? 1 : 4294967295.0);
            case "HALF_FLOAT" -> Float.float16ToFloat(in.getShort(at));
            case "FLOAT" -> in.getFloat(at);
            default -> throw new IOException("unknown pixel type " + type);
        };
    }

    /** The bits of each component of {@code UNSIGNED_SHORT_5_6_5} and its like, the first first; null for other types. */
    private static int[] packed(String type) throws IOException {
        for (String whole : List.of("UNSIGNED_BYTE_", "UNSIGNED_SHORT_", "UNSIGNED_INT_")) {
            if (type.startsWith(whole)) {
                String[] widths = type.substring(whole.length()).replace("_REV", "").split("_");
                int[] bits = new int[widths.length];
                for (int i = 0; i < bits.length; i++) {
                    // The names of the reversed ones give the last component first.
                    String width = widths[type.endsWith("_REV") ? bits.length - 1 - i : i];
                    if (!width.matches("\\d{1,2}")) {
                        throw new IOException("unknown pixel type " + type);
                    }
                    bits[i] = Integer.parseInt(width);
                }
                int expected = whole.contains("BYTE") ? 8 : whole.contains("SHORT") ? 16 : 32;
                if (Arrays.stream(bits).sum() != expected || bits.length < 3) {
                    throw new IOException("unknown pixel type " + type);
                }
                return bits;
            }
        }
        return null;
    }

    /** Component {@code c} of a packed texel: the first in the highest bits, or the lowest in a reversed type. */
    private static double field(ByteBuffer in, int at, int bytes, int[] bits, int c, boolean reversed, boolean integer) {
        long texel = bytes == 1 ? in.get(at) & 0xFF : bytes == 2 ? in.getShort(at) & 0xFFFF : in.getInt(at) & 0xFFFFFFFFL;
        int before = 0;
        for (int i = 0; i < c; i++) {
            before += bits[i];
        }
        long most = (1L << bits[c]) - 1;
        long value = texel >> (reversed ? before : bytes * 8 - before - bits[c]) & most;
        return integer ? value : value / (double) most;
    }
}
