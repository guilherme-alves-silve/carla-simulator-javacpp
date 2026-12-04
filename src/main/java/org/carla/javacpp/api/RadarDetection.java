package org.carla.javacpp.api;

/**
 * One detection of the RADAR sensor.
 *
 * <p>The radar reports what it sees in spherical coordinates around
 * itself: the distance to the object ({@code depth}), the two angles
 * that give the direction of the object ({@code azimuth} around the
 * up axis, {@code altitude} around the right axis) and the speed of
 * the object along the line of sight ({@code velocity}).</p>
 *
 * <p>The Cartesian point is not sent by the server, it is rebuilt
 * here, with the same formula the examples of CARLA use:</p>
 *
 * <pre>
 * x = depth * cos(altitude) * cos(azimuth)
 * y = depth * cos(altitude) * sin(azimuth)
 * z = depth * sin(altitude)
 * </pre>
 *
 * @param velocity radial velocity, in meters per second; positive
 *                 when the object moves away from the sensor.
 * @param azimuth  angle around the up axis, in radians.
 * @param altitude angle around the right axis, in radians.
 * @param depth    distance to the detection, in meters.
 */
public record RadarDetection(float velocity, float azimuth, float altitude, float depth) {

    /**
     * Returns the position of the detection on the forward axis of
     * the sensor.
     *
     * @return {@code depth * cos(altitude) * cos(azimuth)}, in meters.
     */
    public float x() {
        return (float) (depth * Math.cos(altitude) * Math.cos(azimuth));
    }

    /**
     * Returns the position of the detection on the right axis of the
     * sensor.
     *
     * @return {@code depth * cos(altitude) * sin(azimuth)}, in meters.
     */
    public float y() {
        return (float) (depth * Math.cos(altitude) * Math.sin(azimuth));
    }

    /**
     * Returns the position of the detection on the up axis of the
     * sensor.
     *
     * @return {@code depth * sin(altitude)}, in meters.
     */
    public float z() {
        return (float) (depth * Math.sin(altitude));
    }
}
