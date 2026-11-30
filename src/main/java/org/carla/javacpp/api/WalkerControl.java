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
}
