package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * A pedestrian actor: an actor that walks on the sidewalks instead of
 * driving on the roads.
 *
 * <p>This is a typed view over {@link Actor}; the underlying native
 * handle is the same, but {@code Walker} exposes the walker-specific
 * operations, such as the walking control.</p>
 *
 * @see World#spawnWalker(Blueprint, Transform)
 * @see World#trySpawnWalker(Blueprint, Transform)
 */
public final class Walker extends Actor {

    Walker(CarlaNative.ActorHandle handle) {
        super(handle);
    }

    /**
     * Sends a walking command to this pedestrian.
     *
     * @param control structured walker control; must be non-null.
     * @throws CarlaException          if the walker is already closed.
     * @throws IllegalArgumentException if {@code control} is
     *                                  {@code null}.
     */
    public void applyControl(WalkerControl control) {
        if (control == null) {
            throw new IllegalArgumentException("control cannot be null");
        }
        handle().ApplyWalkerControl(
            (float) control.directionX(),
            (float) control.directionY(),
            (float) control.directionZ(),
            control.speed(),
            control.jump());
    }

    /**
     * Returns the control last applied to this pedestrian.
     *
     * <p>The value is the one received in the last tick of the
     * simulation; it does not call the server.</p>
     *
     * @return the last control applied to this walker.
     * @throws CarlaException if the walker is already closed.
     */
    public WalkerControl getWalkerControl() {
        return new WalkerControl(
            handle().GetWalkerControlDirectionX(),
            handle().GetWalkerControlDirectionY(),
            handle().GetWalkerControlDirectionZ(),
            handle().GetWalkerControlSpeed(),
            handle().GetWalkerControlJump());
    }
}
