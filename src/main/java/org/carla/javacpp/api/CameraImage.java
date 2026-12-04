package org.carla.javacpp.api;

import java.awt.image.BufferedImage;

/**
 * A single BGRA frame received from a {@link Camera}.
 *
 * <p>The pixel buffer is a tightly packed, top-to-bottom,
 * left-to-right byte array of length
 * {@code width * height * 4}. The order inside each pixel is
 * {@code B, G, R, A}.</p>
 *
 * <p>The instance is immutable; the underlying {@code byte[]}
 * stays valid for the lifetime of the {@code CameraImage} and is
 * not copied when the value is consumed.</p>
 *
 * @param frame     simulation frame id, as reported by the server.
 * @param timestamp simulation timestamp of the frame, in seconds
 *                  since the start of the simulation.
 * @param width     image width in pixels.
 * @param height    image height in pixels.
 * @param bgra      raw BGRA pixel buffer; length is
 *                  {@code width * height * 4}.
 * @see Camera#pollImage(long)
 * @see Camera#listen(CameraImageListener)
 */
public record CameraImage(
    long frame,
    double timestamp,
    int width,
    int height,
    byte[] bgra
) {

    /**
     * Converts this frame to a {@link BufferedImage} for display or
     * further processing.
     *
     * <p>The returned image is a fresh {@code TYPE_INT_ARGB}
     * instance that does not share storage with the underlying
     * {@code bgra} buffer, so the {@code CameraImage} can be
     * released without invalidating the image.</p>
     *
     * @return a new {@code BufferedImage} with the same width,
     *         height and pixel content.
     */
    public BufferedImage toBufferedImage() {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = (y * width + x) * 4;
                int b = bgra[i] & 0xFF;
                int g = bgra[i + 1] & 0xFF;
                int r = bgra[i + 2] & 0xFF;
                int argb = (0xFF << 24) | (r << 16) | (g << 8) | b;
                image.setRGB(x, y, argb);
            }
        }

        return image;
    }

    /**
     * Returns the distance to the surface seen by the camera, in
     * meters.
     *
     * <p>The depth camera hides the distance in the 24 bits of the
     * pixel, from the least significant byte to the most significant
     * one:</p>
     *
     * <pre>
     * raw      = R + G * 256 + B * 65536
     * normalized = raw / (256 * 256 * 256 - 1)
     * meters     = 1000 * normalized
     * </pre>
     *
     * <p>The divisor is the largest value the 24 bits can hold, so
     * the normalized value is the fraction of the 1000 meters the
     * camera can see.</p>
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the distance, in meters, or 0 when the pixel is out of
     *         the image.
     */
    public float depthMetersAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return 0f;
        }
        int i = (y * width + x) * 4;
        int raw = (bgra[i + 2] & 0xFF)
            + ((bgra[i + 1] & 0xFF) * 256)
            + ((bgra[i] & 0xFF) * 256 * 256);
        return raw * (1000f / (256f * 256f * 256f - 1f));
    }

    /**
     * Returns the distance to the surface seen by the camera, for
     * every pixel of the frame.
     *
     * @return the distances, in meters, in the order of the pixels.
     */
    public float[] depthMeters() {
        var depths = new float[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                depths[y * width + x] = depthMetersAt(x, y);
            }
        }
        return depths;
    }

    /**
     * Returns the tag of the object seen by the camera at a pixel.
     *
     * <p>The semantic segmentation camera puts the tag of the object
     * in the red channel, and the instance segmentation camera does
     * the same, plus the id of the actor in the other two
     * channels.</p>
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the tag of the object, or 0 when the pixel is out of
     *         the image.
     * @see CityObjectLabel
     */
    public int semanticTagAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return 0;
        }
        int i = (y * width + x) * 4;
        return bgra[i + 2] & 0xFF;
    }

    /**
     * Returns the tag of the object seen by the camera, for every
     * pixel of the frame.
     *
     * @return the tags, in the order of the pixels.
     */
    public int[] semanticTags() {
        var tags = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                tags[y * width + x] = semanticTagAt(x, y);
            }
        }
        return tags;
    }

    /**
     * Returns the id of the actor seen by the camera at a pixel.
     *
     * <p>The instance segmentation camera splits the 16 bits that are
     * left of the pixel between the green and the blue channels: the
     * green one holds the least significant byte and the blue one
     * holds the most significant byte.</p>
     *
     * <pre>
     * id = (B &lt;&lt; 8) | G
     * </pre>
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the id of the actor, or 0 when the pixel is out of the
     *         image.
     */
    public int instanceIdAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return 0;
        }
        int i = (y * width + x) * 4;
        return ((bgra[i] & 0xFF) << 8) | (bgra[i + 1] & 0xFF);
    }

    /**
     * Returns the id of the actor seen by the camera, for every pixel
     * of the frame.
     *
     * @return the ids, in the order of the pixels.
     */
    public int[] instanceIds() {
        var ids = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                ids[y * width + x] = instanceIdAt(x, y);
            }
        }
        return ids;
    }

    /**
     * Paints the frame with the CityScapes palette, so a human can
     * read the segmentation.
     *
     * <p>The tag of each pixel is looked up in the palette of
     * {@link CityObjectLabel}. A tag that no label owns is painted
     * black.</p>
     *
     * @return a new image with the colors of the palette.
     */
    public BufferedImage toCityScapesRgb() {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int tag = semanticTagAt(x, y);
                Color color;
                try {
                    color = CityObjectLabel.fromTag(tag).color();
                } catch (CarlaException e) {
                    color = new Color(0, 0, 0);
                }
                int rgb = (color.r() << 16) | (color.g() << 8) | color.b();
                image.setRGB(x, y, rgb);
            }
        }
        return image;
    }
}
