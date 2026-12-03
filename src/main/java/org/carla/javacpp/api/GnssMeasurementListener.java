package org.carla.javacpp.api;

/**
 * Callback invoked by a {@link GnssSensor} for every received
 * measurement.
 *
 * <p>The callback is invoked from a single dedicated daemon thread
 * per sensor. Long-running work should be offloaded to a
 * user-controlled executor, since blocking this thread gates the
 * reception of further measurements.</p>
 *
 * @see GnssSensor#listen(GnssMeasurementListener)
 */
@FunctionalInterface
public interface GnssMeasurementListener {

    /**
     * Handles a single GNSS measurement.
     *
     * @param measurement the measurement just received from the
     *                    server. The listener may keep a reference
     *                    to the measurement; the value is immutable.
     */
    void onMeasurement(GnssMeasurement measurement);
}
