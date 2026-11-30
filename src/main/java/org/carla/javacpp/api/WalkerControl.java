package org.carla.javacpp.api;

/**
 * A single walker (pedestrian) control command.
 *
 * <p>Mirrors {@code carla::rpc::WalkerControl} of the CARLA C++ SDK:
 * a direction, a walking speed and a jump flag. The direction is a
 * 3D vector — {@code (1, 0, 0)} walks straight ahead, relative to
 * the orientation of the walker.</p>
 *
 * @param directionX x component of the walking direction.
 * @param directionY y component of the walking direction.
 * @param directionZ z component of the walking direction.
 * @param speed      walking speed, in m/s.
 * @param jump       whether the walker jumps while walking.
 */
public record WalkerControl(double directionX,
                            double directionY,
                            double directionZ,
                            float speed,
                            boolean jump) {

    /**
     * Returns the walking direction as a vector.
     *
     * @return the direction, in the frame of the walker.
     */
    public Vector3D direction() {
        return new Vector3D(directionX, directionY, directionZ);
    }

    /**
     * A walker control that walks straight ahead at the given speed.
     *
     * @param speed walking speed, in m/s.
     * @return the control command.
     */
    public static WalkerControl forward(float speed) {
        return new WalkerControl(1.0, 0.0, 0.0, speed, false);
    }

    /**
     * A walker control that walks straight ahead at the given speed and
     * jumps.
     *
     * @param speed walking speed, in m/s.
     * @return the control command.
     */
    public static WalkerControl forwardJumping(float speed) {
        return new WalkerControl(1.0, 0.0, 0.0, speed, true);
    }

    /**
     * A walker control that walks to the left at the given speed.
     *
     * @param speed walking speed, in m/s.
     * @return the control command.
     */
    public static WalkerControl left(float speed) {
        return new WalkerControl(0.0, -1.0, 0.0, speed, false);
    }

    /**
     * A walker control that walks to the right at the given speed.
     *
     * @param speed walking speed, in m/s.
     * @return the control command.
     */
    public static WalkerControl right(float speed) {
        return new WalkerControl(0.0, 1.0, 0.0, speed, false);
    }

    /**
     * A walker control that walks backwards at the given speed.
     *
     * @param speed walking speed, in m/s.
     * @return the control command.
     */
    public static WalkerControl backward(float speed) {
        return new WalkerControl(-1.0, 0.0, 0.0, speed, false);
    }

    /**
     * A walker control that walks towards an arbitrary direction, in
     * the frame of the walker.
     *
     * <p>The direction is relative to the orientation of the walker:
     * {@code (1, 0, 0)} walks straight ahead, {@code (0, 1, 0)} walks
     * to the right and {@code (0, -1, 0)} walks to the left.</p>
     *
     * @param direction the walking direction; must be non-null.
     * @param speed     walking speed, in m/s.
     * @return the control command.
     * @throws IllegalArgumentException if {@code direction} is
     *                                  {@code null}.
     */
    public static WalkerControl of(Vector3D direction, float speed) {
        return of(direction, speed, false);
    }

    /**
     * A walker control that walks towards an arbitrary direction, in
     * the frame of the walker, optionally jumping.
     *
     * @param direction the walking direction; must be non-null.
     * @param speed     walking speed, in m/s.
     * @param jump      whether the walker jumps while walking.
     * @return the control command.
     * @throws IllegalArgumentException if {@code direction} is
     *                                  {@code null}.
     */
    public static WalkerControl of(Vector3D direction, float speed, boolean jump) {
        if (null == direction) {
            throw new IllegalArgumentException("direction cannot be null");
        }
        return new WalkerControl(direction.x(), direction.y(), direction.z(), speed, jump);
    }
}
