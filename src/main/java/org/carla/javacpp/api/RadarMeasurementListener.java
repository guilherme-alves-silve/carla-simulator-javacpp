package org.carla.javacpp.api;

/**
 * Callback invoked by a {@link RadarSensor} for every received
 * measurement.
 *
 * <p>The callback is invoked from a single dedicated daemon thread
 * per sensor. Long-running work should be offloaded to a
 * user-controlled executor, since blocking this thread gates the
 * reception of further measurements.</p>
 *
 * @see RadarSensor#listen(RadarMeasurementListener)
 */
@FunctionalInterface
public interface RadarMeasurementListener {

    /**
     * Handles a single RADAR measurement.
     *
     * @param measurement the measurement just received from the
     *                    server. The listener may keep a reference
     *                    to the measurement; the underlying list of
     *                    detections is owned by the
     *                    {@code RadarMeasurement} record.
     */
    void onMeasurement(RadarMeasurement measurement);
}
