package org.carla.javacpp.api;

/**
 * An RGB color, used by the debug shapes drawn in the world.
 *
 * <p>The channels are integers in the {@code [0, 255]} range, the same
 * range the CARLA client SDK uses. The instance is immutable.</p>
 *
 * @param r red channel.
 * @param g green channel.
 * @param b blue channel.
 * @see DebugHelper
 */
public record Color(int r, int g, int b) {

    /**
     * Canonical constructor with eager validation.
     *
     * @throws IllegalArgumentException if any channel is outside the
     *                                  {@code [0, 255]} range.
     */
    public Color {
        if (r < 0 || r > 255) {
            throw new IllegalArgumentException("the red channel must be in [0, 255]!");
        }
        if (g < 0 || g > 255) {
            throw new IllegalArgumentException("the green channel must be in [0, 255]!");
        }
        if (b < 0 || b > 255) {
            throw new IllegalArgumentException("the blue channel must be in [0, 255]!");
        }
    }

    /**
     * @return the red color, the default of the debug shapes.
     */
    public static Color red() {
        return new Color(255, 0, 0);
    }

    /**
     * @return the green color.
     */
    public static Color green() {
        return new Color(0, 255, 0);
    }

    /**
     * @return the blue color.
     */
    public static Color blue() {
        return new Color(0, 0, 255);
    }

    /**
     * @return the yellow color.
     */
    public static Color yellow() {
        return new Color(255, 255, 0);
    }

    /**
     * @return the white color.
     */
    public static Color white() {
        return new Color(255, 255, 255);
    }
}
