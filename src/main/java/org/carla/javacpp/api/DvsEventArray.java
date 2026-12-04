package org.carla.javacpp.api;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * A batch of events of the DVS camera.
 *
 * <p>The camera has the size of an image, but it does not fill it:
 * the events are the pixels that changed. The batch also carries the
 * size of the image, so the events can be placed on it.</p>
 *
 * @param frame     simulation frame id, as reported by the server.
 * @param timestamp simulation timestamp of the batch, in seconds
 *                  since the start of the simulation.
 * @param width     image width, in pixels.
 * @param height    image height, in pixels.
 * @param events    the events, in the order the server sent them.
 * @see DvsSensor#pollEvents(long)
 */
public record DvsEventArray(
    long frame,
    double timestamp,
    int width,
    int height,
    List<DvsEvent> events
) {

    /**
     * Paints the batch as an image, the way the client SDK does.
     *
     * <p>A positive event paints the pixel blue and a negative event
     * paints it red. The intensity is fixed: the image says where the
     * changes happened, not how many of them.</p>
     *
     * @return a new image with the events of the batch.
     */
    public BufferedImage toImage() {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (var event : events) {
            if (event.x() < 0 || event.x() >= width || event.y() < 0 || event.y() >= height) {
                continue;
            }
            int rgb = event.positive() ? 0x0000FF : 0xFF0000;
            image.setRGB(event.x(), event.y(), rgb);
        }
        return image;
    }

    /**
     * Counts the events of each polarity.
     *
     * @return an array with two values: the number of positive events
     *         and the number of negative ones.
     */
    public int[] polarityCount() {
        int positive = 0;
        int negative = 0;
        for (var event : events) {
            if (event.positive()) {
                positive++;
            } else {
                negative++;
            }
        }
        return new int[] {positive, negative};
    }
}
