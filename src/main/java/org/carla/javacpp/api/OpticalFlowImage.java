package org.carla.javacpp.api;

/**
 * A single frame of the optical flow camera.
 *
 * <p>The optical flow camera does not send a picture of the scene:
 * it sends, for every pixel, how much that point moved on the image
 * plane between two frames. The buffer holds two floats per pixel,
 * the components of the vector, in the order {@code (x, y)}.</p>
 *
 * <p>The components are in the range {@code [-2, 2]}. The motion in
 * pixels is the component times the size of the image, so a
 * displacement of one pixel in an image of 800 pixels wide is
 * {@code 1 / 800}.</p>
 *
 * @param frame     simulation frame id, as reported by the server.
 * @param timestamp simulation timestamp of the frame, in seconds
 *                  since the start of the simulation.
 * @param width     image width, in pixels.
 * @param height    image height, in pixels.
 * @param flow      the components of the flow, two floats per pixel,
 *                  in the order {@code (x, y)}.
 * @see OpticalFlowSensor#pollImage(long)
 */
public record OpticalFlowImage(
    long frame,
    double timestamp,
    int width,
    int height,
    float[] flow
) {

    /**
     * Returns the horizontal component of the flow at a pixel.
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the component, in the range {@code [-2, 2]}.
     */
    public float flowXAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return 0f;
        }
        return flow[(y * width + x) * 2];
    }

    /**
     * Returns the vertical component of the flow at a pixel.
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the component, in the range {@code [-2, 2]}.
     */
    public float flowYAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return 0f;
        }
        return flow[(y * width + x) * 2 + 1];
    }

    /**
     * Returns the horizontal motion of a pixel, in pixels of the
     * image.
     *
     * <p>The flow is normalized by the size of the image, so the
     * motion in pixels is the component times the width.</p>
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the motion, in pixels.
     */
    public float flowXPixelsAt(int x, int y) {
        return flowXAt(x, y) * width;
    }

    /**
     * Returns the vertical motion of a pixel, in pixels of the image.
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the motion, in pixels.
     */
    public float flowYPixelsAt(int x, int y) {
        return flowYAt(x, y) * height;
    }

    /**
     * Returns the length of the flow vector of a pixel.
     *
     * @param x horizontal coordinate of the pixel, from the left.
     * @param y vertical coordinate of the pixel, from the top.
     * @return the norm of the vector, {@code sqrt(fx² + fy²)}.
     */
    public float magnitudeAt(int x, int y) {
        float fx = flowXAt(x, y);
        float fy = flowYAt(x, y);
        return (float) Math.sqrt(fx * fx + fy * fy);
    }
}
