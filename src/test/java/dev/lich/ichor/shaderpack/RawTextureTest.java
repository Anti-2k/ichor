package dev.lich.ichor.shaderpack;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/** Raw custom textures read as glTexImage reads them. */
class RawTextureTest {
    private static RawTexture read(String line, int... bytes) throws IOException {
        byte[] file = new byte[bytes.length];
        for (int i = 0; i < file.length; i++) {
            file[i] = (byte) bytes[i];
        }
        return RawTexture.read("/lut.dat " + line, path -> path.equals("lut.dat") ? file : null);
    }

    @Test
    void componentsTheFormatLacksAreZeroAndOpaque() throws IOException {
        RawTexture t = read("TEXTURE_2D R8 2 1 RGB UNSIGNED_BYTE", 255, 1, 2, 51, 3, 4);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0.2F, 0, 0, 1}, t.floats(), 1e-6F);
        assertArrayEquals(new float[]{0.2F, 0.4F, 1, 1}, read("TEXTURE_1D RGB8 1 BGR UNSIGNED_BYTE", 255, 102, 51).floats(), 1e-6F);
    }

    @Test
    void rowsWithAndWithoutPadding() throws IOException {
        assertEquals(1, read("TEXTURE_2D R8 1 2 RED UNSIGNED_BYTE", 0, 255).floats()[4]);
        assertEquals(1, read("TEXTURE_2D R8 1 2 RED UNSIGNED_BYTE", 0, 9, 9, 9, 255).floats()[4]);
    }

    @Test
    void packedTypes() throws IOException {
        // Red is in the highest bits of 5_6_5, in the lowest of 2_10_10_10_REV.
        assertArrayEquals(new float[]{1, 0, 0, 1}, read("TEXTURE_1D RGB8 1 RGB UNSIGNED_SHORT_5_6_5", 0x00, 0xF8).floats());
        assertArrayEquals(new float[]{1, 0, 0, 0}, read("TEXTURE_1D RGB10_A2 1 RGBA UNSIGNED_INT_2_10_10_10_REV", 0xFF, 0x03, 0, 0).floats());
    }

    @Test
    void integersAndVolumes() throws IOException {
        RawTexture t = read("TEXTURE_3D RG16UI 1 1 2 RG_INTEGER UNSIGNED_SHORT", 1, 0, 255, 255, 2, 1, 3, 0);
        assertNull(t.floats());
        assertTrue(t.unsigned());
        assertEquals(2, t.depth());
        assertArrayEquals(new int[]{1, 65535, 0, 1, 258, 3, 0, 1}, t.ints());
    }

    @Test
    void whatIsWrongIsSaid() {
        assertThrows(IOException.class, () -> read("TEXTURE_2D RGBA8 2 2 RGBA UNSIGNED_BYTE", 1, 2, 3));
        assertThrows(IOException.class, () -> read("TEXTURE_2D RGBA8 2 RGBA UNSIGNED_BYTE", 1, 2, 3));
        assertThrows(IOException.class, () -> read("TEXTURE_1D RGBA8UI 1 RGBA UNSIGNED_BYTE", 1, 2, 3, 4));
        assertThrows(IOException.class, () -> read("TEXTURE_1D RGBA8 1 RGBA UNSIGNED_SHORT_5_6_5", 1, 2, 3, 4));
    }
}
