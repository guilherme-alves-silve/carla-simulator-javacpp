package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * The AI controller of a pedestrian: the agent that walks a navigation
 * path by itself.
 *
 * <p>The controller is a regular actor, spawned from the blueprint
 * {@code controller.ai.walker}. It is the piece the Python client calls
 * {@code client.bake_walker_controller()}: once it is started, it walks
 * the pedestrian towards the destinations it receives.</p>
 *
 * <p>This is a typed view over {@link Actor}; the underlying native
 * handle is the same, but {@code WalkerController} exposes the
 * controller-specific operations.</p>
 *
 * <p>The controller must be spawned with the walker it drives as its
 * parent; a controller without a parent is rejected by the server as
 * soon as it is started.</p>
 *
 * @see World#spawnWalkerController(Blueprint, Transform, Actor)
 * @see Walker#applyControl(WalkerControl)
 */
public final class WalkerController extends Actor {

    WalkerController(CarlaNative.ActorHandle handle) {
        super(handle);
    }

    /**
     * Returns the walker this controller drives.
     *
     * <p>It is the parent of the controller, the actor it was spawned
     * with.</p>
     *
     * @return the walker driven by the controller, or {@code null} when
     *         the controller has no parent.
     * @throws CarlaException if the controller is already closed.
     */
    public Walker getWalker() {
        var parent = handle().GetParent();
        return parent == null || parent.isNull() ? null : new Walker(parent);
    }

    /**
     * Starts the controller, so the pedestrian begins to walk.
     *
     * <p>The controller does nothing until it is started. Starting it
     * also puts the walker on the navigation mesh, so the speed and the
     * target only work after this call.</p>
     *
     * @throws CarlaException if the controller is already closed, is
     *                        not a walker controller on the server
     *                        side, or has no walker to drive.
     */
    public void start() {
        handle().StartWalkerController();
    }

    /**
     * Stops the controller, so the pedestrian stands still where it is.
     *
     * @throws CarlaException if the controller is already closed or is
     *                        not a walker controller on the server side.
     */
    public void stop() {
        handle().StopWalkerController();
    }

    /**
     * Sends the pedestrian to a world location, walking along the
     * sidewalks.
     *
     * @param destination the location to walk to; must be non-null.
     * @throws CarlaException          if the controller is already closed
     *                                  or is not a walker controller.
     * @throws IllegalArgumentException if {@code destination} is
     *                                  {@code null}.
     */
    public void goToLocation(Location destination) {
        if (null == destination) {
            throw new IllegalArgumentException("destination cannot be null");
        }
        handle().GoToLocationWalkerController(destination.toNative());
    }

    /**
     * Sets the maximum walking speed of the controller.
     *
     * <p>The controller has to be started first: the walker joins the
     * navigation mesh when the controller starts, and the speed is a
     * property of that navigation path. Setting it before
     * {@link #start()} is silently ignored by the server.</p>
     *
     * @param maxSpeed the speed limit, in m/s; the default of CARLA is
     *                 {@code 1.4} m/s.
     * @throws CarlaException if the controller is already closed or is
     *                        not a walker controller on the server side.
     */
    public void setMaxSpeed(float maxSpeed) {
        handle().SetWalkerControllerMaxSpeed(maxSpeed);
    }
}
