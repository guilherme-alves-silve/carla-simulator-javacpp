package org.carla.javacpp.api;

/**
 * Callback invoked by an {@link OpticalFlowSensor} for every received
 * frame.
 *
 * <p>The callback is invoked from a single dedicated daemon thread
 * per sensor. Long-running work should be offloaded to a
 * user-controlled executor, since blocking this thread gates the
 * reception of further frames.</p>
 *
 * @see OpticalFlowSensor#listen(OpticalFlowImageListener)
 */
@FunctionalInterface
public interface OpticalFlowImageListener {

    /**
     * Handles a single optical flow frame.
     *
     * @param image the frame just received from the server. The
     *              listener may keep a reference to the frame; the
     *              underlying buffer is owned by the
     *              {@code OpticalFlowImage} record.
     */
    void onImage(OpticalFlowImage image);
}
