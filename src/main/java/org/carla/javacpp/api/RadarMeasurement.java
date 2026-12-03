package org.carla.javacpp.api;

import java.util.List;

/**
 * A single measurement of the RADAR sensor: the set of the objects
 * the radar sees at a given instant.
 *
 * @param frame      simulation frame id, as reported by the server.
 * @param timestamp  simulation timestamp of the measurement, in
 *                   seconds since the start of the simulation.
 * @param detections the detections, in the order the server sent
 *                   them.
 * @see RadarSensor#pollMeasurement(long)
 * @see RadarSensor#listen(RadarMeasurementListener)
 */
public record RadarMeasurement(
    long frame,
    double timestamp,
    List<RadarDetection> detections
) {
}
