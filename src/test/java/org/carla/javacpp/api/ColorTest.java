package org.carla.javacpp.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Pure Java unit tests for the color of the debug shapes.
 */
class ColorTest {

    @Test
    void theColorExposesTheThreeChannels() {
        var color = new Color(12, 34, 56);

        assertEquals(12, color.r());
        assertEquals(34, color.g());
        assertEquals(56, color.b());
    }

    @Test
    void thePresetsAreTheColorsTheySay() {
        assertEquals(new Color(255, 0, 0), Color.red());
        assertEquals(new Color(0, 255, 0), Color.green());
        assertEquals(new Color(0, 0, 255), Color.blue());
        assertEquals(new Color(255, 255, 0), Color.yellow());
        assertEquals(new Color(255, 255, 255), Color.white());
    }

    @Test
    void aChannelOutsideTheRangeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Color(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Color(0, 256, 0));
        assertThrows(IllegalArgumentException.class, () -> new Color(0, 0, -1));
    }
}
