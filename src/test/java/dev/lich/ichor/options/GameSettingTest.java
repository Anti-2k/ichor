package dev.lich.ichor.options;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Brightness slider: the game's range on its left half, up to 1200% on the right. */
class GameSettingTest {
    @Test
    void ends() {
        assertEquals(0f, GameSetting.brightness(0));
        assertEquals(1f, GameSetting.brightness(0.5f));
        assertEquals(12f, GameSetting.brightness(1));
        assertEquals(0.5f, GameSetting.brightness(0.25f));
    }

    /** The slider is 57 pixels long: Bright has to be on one of them, and a value's knob where it was set. */
    @Test
    void pixels() {
        boolean bright = false;
        float last = -1;
        for (int x = 0; x <= 57; x++) {
            float position = x / 57f;
            float value = GameSetting.brightness(position);
            assertTrue(value >= last, "falls at " + x);
            assertEquals(position, GameSetting.brightnessPosition(value), 0.0101f);
            bright |= value == 1;
            last = value;
        }
        assertTrue(bright);
    }

    /** At the slider's end the game's light map formula gives white for the least light it starts from (0.03). */
    @Test
    void fullbright() {
        float v = 0.03f;
        float g = GameSetting.MAX_BRIGHTNESS;
        float lifted = v * (1 - g) + (1 - (1 - v) * (1 - v) * (1 - v) * (1 - v)) * g;
        assertTrue(lifted * 0.96f + 0.03f >= 1);
    }
}
