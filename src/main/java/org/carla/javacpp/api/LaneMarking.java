package org.carla.javacpp.api;

/**
 * One lane marking crossed by the lane invasion sensor.
 *
 * <p>The sensor does not report a "crossed the line" flag: it
 * reports <em>which</em> line was crossed. The line comes with its
 * type, its color, the direction of the lane change it allows and
 * its width.</p>
 *
 * @param type       the kind of the marking.
 * @param color      the color of the marking.
 * @param laneChange the lane changes the marking allows.
 * @param width      the width of the marking, in meters.
 */
public record LaneMarking(
    Type type,
    Color color,
    LaneChange laneChange,
    double width
) {

    /**
     * The kind of a lane marking.
     *
     * <p>The values are the ones of the enum
     * {@code carla::road::element::LaneMarking::Type} of the client
     * SDK.</p>
     */
    public enum Type {
        OTHER(0),
        BROKEN(1),
        SOLID(2),
        SOLID_SOLID(3),
        SOLID_BROKEN(4),
        BROKEN_SOLID(5),
        BROKEN_BROKEN(6),
        BOTTS_DOTS(7),
        GRASS(8),
        CURB(9),
        NONE(10);

        private final int value;

        Type(int value) {
            this.value = value;
        }

        /**
         * Returns the value of the enum of the client SDK.
         *
         * @return the value, from 0 to 10.
         */
        public int value() {
            return value;
        }

        /**
         * Finds the kind of a value of the enum of the client SDK.
         *
         * @param value the value read from the native layer.
         * @return the matching kind.
         * @throws CarlaException if the value is unknown.
         */
        public static Type fromValue(int value) {
            for (var type : values()) {
                if (type.value == value) {
                    return type;
                }
            }
            throw new CarlaException("unknown lane marking type: " + value);
        }
    }

    /**
     * The color of a lane marking.
     *
     * <p>The values are the ones of the enum
     * {@code carla::road::element::LaneMarking::Color} of the client
     * SDK.</p>
     */
    public enum Color {
        STANDARD(0),
        BLUE(1),
        GREEN(2),
        RED(3),
        YELLOW(4),
        OTHER(5);

        private final int value;

        Color(int value) {
            this.value = value;
        }

        /**
         * Returns the value of the enum of the client SDK.
         *
         * @return the value, from 0 to 5.
         */
        public int value() {
            return value;
        }

        /**
         * Finds the color of a value of the enum of the client SDK.
         *
         * @param value the value read from the native layer.
         * @return the matching color.
         * @throws CarlaException if the value is unknown.
         */
        public static Color fromValue(int value) {
            for (var color : values()) {
                if (color.value == value) {
                    return color;
                }
            }
            throw new CarlaException("unknown lane marking color: " + value);
        }
    }

    /**
     * The lane changes a marking allows.
     *
     * <p>The values are a bit field: {@code 0x01} allows the change
     * to the right, {@code 0x02} allows the change to the left, and
     * {@code 0x03} allows both.</p>
     */
    public enum LaneChange {
        NONE(0x00),
        RIGHT(0x01),
        LEFT(0x02),
        BOTH(0x03);

        private final int value;

        LaneChange(int value) {
            this.value = value;
        }

        /**
         * Returns the value of the bit field.
         *
         * @return the value, from 0 to 3.
         */
        public int value() {
            return value;
        }

        /**
         * Finds the lane change of a value of the bit field.
         *
         * @param value the value read from the native layer.
         * @return the matching lane change.
         * @throws CarlaException if the value is unknown.
         */
        public static LaneChange fromValue(int value) {
            for (var change : values()) {
                if (change.value == value) {
                    return change;
                }
            }
            throw new CarlaException("unknown lane change: " + value);
        }
    }
}
