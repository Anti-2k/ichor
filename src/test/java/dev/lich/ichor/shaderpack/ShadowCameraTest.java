package dev.lich.ichor.shaderpack;

import dev.lich.ichor.gl.Mat4;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shadow map's camera: where it looks from, and that nothing that casts a shadow into view is left out. */
class ShadowCameraTest {
    private static WorldState world(float celestialAngle) {
        WorldState w = new WorldState();
        w.celestialAngle = celestialAngle;
        w.cameraX = 1234.5;
        w.cameraY = 70;
        w.cameraZ = -987.25;
        return w;
    }

    @Test
    void looksDownAtNoon() {
        ShadowCamera c = new ShadowCamera();
        c.aim(world(0), new ShaderDirectives());
        // The way to the light is the third row: up, for the sun and at midnight for the moon.
        assertEquals(1, c.modelView[6], 1e-5);
        c.aim(world(0.5F), new ShaderDirectives());
        assertEquals(1, c.modelView[6], 1e-5);
        // In the morning the sun is in the east.
        c.aim(world(0.875F), new ShaderDirectives());
        assertTrue(c.modelView[2] > 0.5);
        assertTrue(c.modelView[6] > 0.5);
    }

    @Test
    void keepsWhateverCastsIntoView() {
        Random random = new Random(1);
        float[] scratch = new float[16];
        float[] clip = new float[4];
        int culled = 0;
        for (int round = 0; round < 50; round++) {
            ShaderDirectives d = new ShaderDirectives();
            d.sunPathRotation = random.nextInt(-40, 41);
            ShadowCamera c = new ShadowCamera();
            c.aim(world(random.nextFloat()), d);
            float[] view = new float[16];
            Mat4.identity(view);
            Mat4.rotate(view, random.nextInt(-90, 91), 1, 0, 0, scratch);
            Mat4.rotate(view, random.nextInt(360), 0, 1, 0, scratch);
            float[] projection = new float[16];
            Mat4.identity(projection);
            Mat4.frustum(projection, -0.05, 0.05, -0.03, 0.03, 0.05, 400, scratch);
            c.castersFor(view, projection, d);
            float[] both = new float[16];
            Mat4.multiply(projection, view, both);
            float[] light = new float[16];
            Mat4.multiply(c.projection, c.modelView, light);
            for (int i = 0; i < 2000; i++) {
                float x = random.nextFloat(-150, 150);
                float y = random.nextFloat(-150, 150);
                float z = random.nextFloat(-150, 150);
                float up = random.nextFloat(0, 100);
                Mat4.transform(both, x, y, z, 1, clip);
                boolean seen = inside(clip);
                float cx = x + c.modelView[2] * up;
                float cy = y + c.modelView[6] * up;
                float cz = z + c.modelView[10] * up;
                Mat4.transform(light, cx, cy, cz, 1, clip);
                boolean reaches = c.reaches(cx - 0.5, cy - 0.5, cz - 0.5, cx + 0.5, cy + 0.5, cz + 0.5);
                if (seen && inside(clip)) {
                    assertTrue(reaches);
                }
                culled += reaches ? 0 : 1;
            }
        }
        assertTrue(culled > 50_000, culled + " of 100000 left out");
    }

    @Test
    void boundsHoldTheLightsView() {
        ShadowCamera c = new ShadowCamera();
        ShaderDirectives d = new ShaderDirectives();
        d.shadowDistance = 64;
        c.aim(world(0), d);
        // Moved by a step of up to an interval and a half.
        assertEquals(64, c.max[0], 3);
        assertEquals(-64, c.min[2], 3);
        assertFalse(c.reaches(80, 0, 0, 96, 16, 16));
        assertTrue(c.reaches(50, 0, 0, 66, 16, 16));
    }

    private static boolean inside(float[] clip) {
        return Math.abs(clip[0]) <= clip[3] && Math.abs(clip[1]) <= clip[3] && Math.abs(clip[2]) <= clip[3];
    }
}
