package org.carla.javacpp.api;

/**
 * The classes of the objects that the semantic segmentation camera
 * can tell apart.
 *
 * <p>The tag of a pixel is the number of the label: the red channel
 * of the frame of the semantic segmentation camera holds it, and the
 * green and the blue channels hold the id of the actor when the
 * camera is the one of the instance segmentation.</p>
 *
 * <p>The colors are the ones of the CityScapes palette, the palette
 * that CARLA uses to paint the segmentation: they are here so the
 * frames can be shown to a human without a legend.</p>
 *
 * @see CameraImage#semanticTagAt(int, int)
 * @see CameraImage#toCityScapesRgb()
 */
public enum CityObjectLabel {

    NONE(0, 0, 0, 0),
    ROADS(1, 128, 64, 128),
    SIDEWALKS(2, 244, 35, 232),
    BUILDINGS(3, 70, 70, 70),
    WALLS(4, 102, 102, 156),
    FENCES(5, 190, 153, 153),
    POLES(6, 153, 153, 153),
    TRAFFIC_LIGHT(7, 250, 170, 30),
    TRAFFIC_SIGNS(8, 220, 220, 0),
    VEGETATION(9, 107, 142, 35),
    TERRAIN(10, 152, 251, 152),
    SKY(11, 70, 130, 180),
    PEDESTRIANS(12, 220, 20, 60),
    RIDER(13, 255, 0, 0),
    CAR(14, 0, 0, 142),
    TRUCK(15, 0, 0, 70),
    BUS(16, 0, 60, 100),
    TRAIN(17, 0, 80, 100),
    MOTORCYCLE(18, 0, 0, 230),
    BICYCLE(19, 119, 11, 32),
    STATIC(20, 110, 190, 160),
    DYNAMIC(21, 170, 120, 50),
    OTHER(22, 55, 90, 80),
    WATER(23, 45, 60, 150),
    ROAD_LINES(24, 157, 234, 50),
    GROUND(25, 81, 0, 81),
    BRIDGE(26, 150, 100, 100),
    RAIL_TRACK(27, 230, 150, 140),
    GUARD_RAIL(28, 180, 165, 180);

    private final int tag;
    private final int red;
    private final int green;
    private final int blue;

    CityObjectLabel(int tag, int red, int green, int blue) {
        this.tag = tag;
        this.red = red;
        this.green = green;
        this.blue = blue;
    }

    /**
     * Returns the tag of the label, the number the server puts in the
     * red channel of the frame.
     *
     * @return the tag, from 0 to 28.
     */
    public int tag() {
        return tag;
    }

    /**
     * Returns the color of the label in the CityScapes palette.
     *
     * @return the color, with the three channels in `[0, 255]`.
     */
    public Color color() {
        return new Color(red, green, blue);
    }

    /**
     * Finds the label of a tag.
     *
     * @param tag the tag read from the frame.
     * @return the matching label.
     * @throws CarlaException if no label has that tag.
     */
    public static CityObjectLabel fromTag(int tag) {
        for (var label : values()) {
            if (label.tag == tag) {
                return label;
            }
        }
        throw new CarlaException("unknown CityScapes tag: " + tag);
    }
}
