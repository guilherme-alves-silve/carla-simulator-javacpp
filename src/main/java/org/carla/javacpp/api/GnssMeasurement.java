package org.carla.javacpp.api;

/**
 * A single measurement of the GNSS sensor.
 *
 * <p>The sensor reports where the vehicle is on the Earth: the
 * latitude and the longitude in degrees, and the altitude in
 * meters above the sea level.</p>
 *
 * @param frame     simulation frame id, as reported by the server.
 * @param timestamp simulation timestamp of the measurement, in
 *                  seconds since the start of the simulation.
 * @param latitude  latitude, in degrees; positive to the north.
 * @param longitude longitude, in degrees; positive to the east.
 * @param altitude  altitude above the sea level, in meters.
 * @see GnssSensor#pollMeasurement(long)
 */
public record GnssMeasurement(
    long frame,
    double timestamp,
    double latitude,
    double longitude,
    double altitude
) {

    /**
     * The mean radius of the Earth, in meters.
     */
    public static final double EARTH_RADIUS_METERS = 6_371_000.0;

    /**
     * Returns the distance between this point and another one, along
     * the surface of the Earth.
     *
     * <p>The distance is the arc of the great circle that joins the
     * two points. The haversine formula is the numerically stable
     * way of computing it:</p>
     *
     * <pre>
     * a = sin(&Delta;&phi; / 2)&#178; + cos(&phi;&#8321;) * cos(&phi;&#8322;) * sin(&Delta;&lambda; / 2)&#178;
     * c = 2 * atan2(sqrt(a), sqrt(1 - a))
     * d = R * c
     * </pre>
     *
     * <p>where {@code &Delta;&phi;} and {@code &Delta;&lambda;} are the
     * differences of the latitudes and of the longitudes, in
     * radians, and {@code R} is the radius of the Earth.</p>
     *
     * @param other the other point of the Earth.
     * @return the distance, in meters.
     */
    public double distanceTo(GnssMeasurement other) {
        double phi1 = Math.toRadians(this.latitude);
        double phi2 = Math.toRadians(other.latitude);
        double deltaPhi = Math.toRadians(other.latitude - this.latitude);
        double deltaLambda = Math.toRadians(other.longitude - this.longitude);

        double sinHalfDeltaPhi = Math.sin(deltaPhi / 2);
        double sinHalfDeltaLambda = Math.sin(deltaLambda / 2);
        double a = sinHalfDeltaPhi * sinHalfDeltaPhi
            + Math.cos(phi1) * Math.cos(phi2) * sinHalfDeltaLambda * sinHalfDeltaLambda;
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }
}
