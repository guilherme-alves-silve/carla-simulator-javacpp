package org.carla.javacpp.api;

/**
 * The kind of data a camera of CARLA sends, and the way to read it.
 *
 * <p>Every camera of the server delivers the very same thing: a
 * buffer of BGRA pixels. What changes is the meaning of the three
 * bytes of the pixel. The RGB camera paints the scene; the depth
 * camera hides a distance in the 24 bits of the pixel; the semantic
 * segmentation camera hides a tag in the red channel; the instance
 * segmentation camera hides the same tag plus the id of the actor in
 * the green and blue channels.</p>
 *
 * <p>The enum carries the id of the blueprint that produces each
 * kind of data, so the binding can spawn the sensor and the caller
 * can decode the frames without guessing.</p>
 *
 * @see Camera#getEncoding()
 * @see CameraImage#depthMetersAt(int, int)
 * @see CameraImage#semanticTagAt(int, int)
 * @see CameraImage#instanceIdAt(int, int)
 */
public enum CameraEncoding {

    /**
     * The plain colours of the scene: 8 bits per channel.
     */
    RGB("sensor.camera.rgb", 24),

    /**
     * The distance to the surface seen by the camera, in meters.
     *
     * <p>The three bytes of the pixel hold the distance, from the
     * least significant one to the most significant one:
     * {@code R + G * 256 + B * 65536}. The value is scaled to the
     * range of 1000 meters.</p>
     */
    DEPTH("sensor.camera.depth", 24),

    /**
     * The class of the object seen by the camera.
     *
     * <p>The red channel holds the tag of the object, and the other
     * two channels are zero.</p>
     */
    SEMANTIC_SEGMENTATION("sensor.camera.semantic_segmentation", 8),

    /**
     * The class and the identity of the object seen by the camera.
     *
     * <p>The red channel holds the tag, and the green and the blue
     * channels hold the id of the actor, 16 bits in all.</p>
     */
    INSTANCE_SEGMENTATION("sensor.camera.instance_segmentation", 24),

    /**
     * The normal of the surface seen by the camera.
     */
    NORMALS("sensor.camera.normals", 24);

    private final String blueprintId;
    private final int bitsPerPixel;

    CameraEncoding(String blueprintId, int bitsPerPixel) {
        this.blueprintId = blueprintId;
        this.bitsPerPixel = bitsPerPixel;
    }

    /**
     * Returns the id of the blueprint that produces this kind of
     * data.
     *
     * @return the blueprint id, for example
     *         {@code "sensor.camera.depth"}.
     */
    public String blueprintId() {
        return blueprintId;
    }

    /**
     * Returns the number of bits of the pixel that carry information.
     *
     * @return 8 for the semantic segmentation, 24 for the others.
     */
    public int bitsPerPixel() {
        return bitsPerPixel;
    }

    /**
     * Tells whether the pixels of this kind of camera carry a
     * distance.
     *
     * @return {@code true} for the depth camera.
     */
    public boolean isDepth() {
        return this == DEPTH;
    }

    /**
     * Tells whether the pixels of this kind of camera carry a tag.
     *
     * @return {@code true} for the semantic and the instance
     *         segmentation cameras.
     */
    public boolean isTagged() {
        return this == SEMANTIC_SEGMENTATION || this == INSTANCE_SEGMENTATION;
    }

    /**
     * Finds the kind of data of a blueprint.
     *
     * @param blueprintId the id of the blueprint, for example
     *                    {@code "sensor.camera.depth"}.
     * @return the matching kind of data.
     * @throws CarlaException if the blueprint is not a camera of CARLA.
     */
    public static CameraEncoding fromBlueprintId(String blueprintId) {
        for (var encoding : values()) {
            if (encoding.blueprintId.equals(blueprintId)) {
                return encoding;
            }
        }
        throw new CarlaException("not a camera of CARLA: " + blueprintId);
    }
}
