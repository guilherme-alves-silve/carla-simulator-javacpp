package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * A vector in 3D world space, expressed in meters using the CARLA
 * left-handed coordinate system.
 *
 * <p>The {@code x} axis points forward, the {@code y} axis points
 * right, and the {@code z} axis points up. The instance is immutable;
 * use the canonical constructor to build a new {@code Vector3D}.</p>
 *
 * <p>It carries the velocities, the accelerations and the bounding
 * boxes of the actors, and the walking direction of a pedestrian.</p>
 *
 * @param x forward component.
 * @param y right component.
 * @param z up component.
 * @see Location
 * @see Actor#getVelocity()
 */
public record Vector3D(double x, double y, double z) {

    /**
     * Marshals this {@code Vector3D} to its native counterpart for
     * use in JNI calls.
     *
     * @return a fresh native value object representing this vector.
     */
    public CarlaNative.Vector3DValue toNative() {
        return new CarlaNative.Vector3DValue()
            .x(x)
            .y(y)
            .z(z);
    }

    /**
     * Builds a {@code Vector3D} from a native value object returned by
     * the JNI layer.
     *
     * <p>Package-private: only the bridge uses this constructor.</p>
     *
     * @param value native value to convert; must be non-null.
     * @return a new {@code Vector3D} with the same components as
     *         {@code value}.
     */
    static Vector3D fromNative(CarlaNative.Vector3DValue value) {
        return new Vector3D(value.x(), value.y(), value.z());
    }
}
