package org.carla.javacpp.api;

/**
 * One event of the DVS camera.
 *
 * <p>The dynamic vision sensor does not send frames: it sends an
 * event every time the brightness of a pixel changes by more than a
 * threshold. The event carries where it happened, when it happened
 * and the sign of the change.</p>
 *
 * <p>The threshold is logarithmic: the sensor measures the intensity
 * in the log scale, and fires when</p>
 *
 * <pre>
 * L(x, y, t) - L(x, y, t - &Delta;t) = polarity * C
 * </pre>
 *
 * <p>where {@code C} is the threshold and {@code L} is the
 * logarithmic intensity of the pixel.</p>
 *
 * @param x               horizontal coordinate of the pixel.
 * @param y               vertical coordinate of the pixel.
 * @param timestampNanos  timestamp of the event, in nanoseconds
 *                        since the start of the episode.
 * @param positive        {@code true} when the pixel got brighter,
 *                        {@code false} when it got darker.
 */
public record DvsEvent(
    int x,
    int y,
    long timestampNanos,
    boolean positive
) {

    /**
     * Returns the timestamp of the event, in seconds since the start
     * of the episode.
     *
     * @return the timestamp, in seconds.
     */
    public double timestampSeconds() {
        return timestampNanos / 1_000_000_000.0;
    }
}
