package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * Represents any actor currently alive in the simulation: a vehicle,
 * a walker, a sensor, a traffic light, and so on.
 *
 * <p>{@code Actor} is the most general wrapper over a CARLA native
 * actor. Subclasses such as {@link Vehicle} expose actor-type
 * specific operations.</p>
 *
 * <p><b>Closing an actor destroys it.</b> The class is
 * {@link AutoCloseable}, and {@link #close()} removes the actor from
 * the simulation before it releases the Java-side handle: an actor
 * that goes out of scope does not stay behind as a ghost.</p>
 *
 * <pre>
 * try (var vehicle = world.spawnVehicle(blueprint, transform)) {
 *     // ... drive it ...
 * }
 * // the vehicle is destroyed on the server and the handle released
 * </pre>
 *
 * <p>The destruction happens only once. {@link #destroy()} refuses to
 * destroy an actor that was already destroyed, and {@link #close()}
 * skips the destruction in that case and only releases the handle.
 * The handle itself is always released, even when the server refuses
 * the destruction.</p>
 *
 * <p>An actor obtained from {@link World#getActor(long)},
 * {@link World#getSpectator()} or {@link ActorList#get(int)} belongs
 * to the simulation and not to the caller: closing its handle
 * releases the memory and nothing else.</p>
 *
 * @see Vehicle
 * @see World#spawnActor(Blueprint, Transform)
 */
public class Actor extends NativeHandle<CarlaNative.ActorHandle> implements IDestroyer {

    /**
     * Whether the actor was destroyed on the server.
     */
    private volatile boolean destroyed;

    /**
     * Whether closing the handle destroys the actor on the server.
     * It is false for the actors the caller does not own.
     */
    private final boolean destroyOnClose;

    Actor(CarlaNative.ActorHandle handle) {
        this(handle, true);
    }

    Actor(CarlaNative.ActorHandle handle, boolean destroyOnClose) {
        super(handle);
        this.destroyOnClose = destroyOnClose;
    }

    /**
     * Returns the unique numeric id assigned by the server to this
     * actor. The id is unique within the current simulation run and
     * can be used to refer to the actor from other APIs.
     *
     * @return the actor id; non-negative.
     * @throws CarlaException if the actor is already closed.
     */
    public long getId() {
        return handle().GetId();
    }

    /**
     * Returns the type id of the blueprint used to spawn this actor
     * (for example {@code "vehicle.tesla.model3"} or
     * {@code "sensor.camera.rgb"}).
     *
     * @return the blueprint type id.
     * @throws CarlaException if the actor is already closed.
     */
    public String getTypeId() {
        return handle().GetTypeId();
    }

    /**
     * Returns the current world transform of the actor.
     *
     * @return the actor's current location and rotation.
     * @throws CarlaException if the actor is already closed.
     */
    public Transform getTransform() {
        return Transform.fromNative(handle().GetTransform());
    }

    /**
     * Returns the parent of the actor, the one it was spawned with.
     *
     * <p>A parent is an actor the new one follows around: the camera
     * of a rig, the sensor of a vehicle, the walker driven by an AI
     * controller. The parent is reported by the server, so this is the
     * authoritative answer to "who drives this actor".</p>
     *
     * @return the parent actor, or {@code null} when the actor has no
     *         parent.
     * @throws CarlaException if the actor is already closed.
     */
    public Actor getParent() {
        var parent = handle().GetParent();
        return parent == null || parent.isNull() ? null : new Actor(parent, false);
    }

    /**
     * Returns the current world location of the actor.
     *
     * <p>This is a convenience shortcut for
     * {@code getTransform().location()}; both calls perform a single
     * round-trip to the server, but this method lets the caller stay
     * focused on the spatial component.</p>
     *
     * @return the actor's current location.
     * @throws CarlaException if the actor is already closed.
     */
    public Location getLocation() {
        return getTransform().location();
    }

    /**
     * Moves the actor to the given world transform.
     *
     * <p>The change is applied by the server on the next tick. It is
     * the way the spectator camera is moved, and the way an actor is
     * teleported in a scripted scenario.</p>
     *
     * @param transform the new pose of the actor; must be non-null.
     * @throws CarlaException          if the actor is already closed.
     * @throws IllegalArgumentException if {@code transform} is
     *                                  {@code null}.
     */
    public void setTransform(Transform transform) {
        if (null == transform) {
            throw new IllegalArgumentException("transform cannot be null");
        }
        handle().SetTransform(transform.toNative());
    }

    /**
     * Moves the actor to the given world location, keeping its
     * orientation.
     *
     * @param location the new location of the actor; must be non-null.
     * @throws CarlaException          if the actor is already closed.
     * @throws IllegalArgumentException if {@code location} is
     *                                  {@code null}.
     */
    public void setLocation(Location location) {
        if (null == location) {
            throw new IllegalArgumentException("location cannot be null");
        }
        handle().SetLocation(location.toNative());
    }

    /**
     * Returns the current velocity of the actor.
     *
     * @return the velocity, in m/s.
     * @throws CarlaException if the actor is already closed.
     */
    public Vector3D getVelocity() {
        return Vector3D.fromNative(handle().GetVelocity());
    }

    /**
     * Returns the current angular velocity of the actor.
     *
     * @return the angular velocity, in rad/s.
     * @throws CarlaException if the actor is already closed.
     */
    public Vector3D getAngularVelocity() {
        return Vector3D.fromNative(handle().GetAngularVelocity());
    }

    /**
     * Returns the current acceleration of the actor.
     *
     * @return the acceleration, in m/s².
     * @throws CarlaException if the actor is already closed.
     */
    public Vector3D getAcceleration() {
        return Vector3D.fromNative(handle().GetAcceleration());
    }

    /**
     * Enables or disables the physics simulation of the actor.
     *
     * <p>With the physics disabled the actor is moved only by the
     * commands the client sends, which is what the traffic manager and
     * the scripted scenarios need.</p>
     *
     * @param enabled when {@code true}, the physics engine moves the
     *                actor.
     * @throws CarlaException if the actor is already closed.
     */
    public void setSimulatePhysics(boolean enabled) {
        handle().SetSimulatePhysics(enabled);
    }

    /**
     * Returns whether the actor is alive on the server.
     *
     * @return {@code true} while the actor has not been destroyed.
     * @throws CarlaException if the actor is already closed.
     */
    public boolean isAlive() {
        return handle().IsAlive();
    }

    /**
     * Returns whether the actor is dormant, that is, not being
     * simulated by the server.
     *
     * @return {@code true} when the actor is dormant.
     * @throws CarlaException if the actor is already closed.
     */
    public boolean isDormant() {
        return handle().IsDormant();
    }

    /**
     * Returns whether the actor is active, that is, being simulated by
     * the server.
     *
     * @return {@code true} when the actor is active.
     * @throws CarlaException if the actor is already closed.
     */
    public boolean isActive() {
        return handle().IsActive();
    }

    /**
     * Destroys the actor on the server, releasing every native
     * resource tied to it (including attached sensors).
     *
     * <p><b>An actor is destroyed once.</b> Calling this method on an
     * actor that was already destroyed raises {@link CarlaException}:
     * there is nothing left to destroy, and the caller has to know
     * that the second attempt did not happen.</p>
     *
     * <p>The handle stays usable after the call: the id, the type id
     * and the transform can still be read, and {@link #isAlive()}
     * reports {@code false}.</p>
     *
     * <p><b>The server has to know the actor.</b> The state of an
     * actor is read from the last frame the client received, so an
     * actor that was just spawned may not be in it yet: the server
     * answers that the actor is invalid, {@code destroy()} returns
     * {@code false}, and nothing is destroyed. Waiting for the actor
     * to show up in {@link World#getActors()} makes the call
     * reliable.</p>
     *
     * @return {@code true} if the server confirmed the destruction,
     *         {@code false} if the actor was already invalid on the
     *         server side.
     * @throws CarlaException if the actor was already destroyed, or
     *                        if it is already closed on the Java side.
     */
    public synchronized boolean destroy() {
        if (destroyed) {
            throw new CarlaException(getClass().getSimpleName() + " was already destroyed");
        }
        boolean confirmed = handle().Destroy();
        if (confirmed) {
            destroyed = true;
        }
        return confirmed;
    }

    /**
     * Tells whether the actor was already destroyed on the server.
     *
     * @return {@code true} after a destruction the server confirmed.
     */
    public boolean isDestroyed() {
        return destroyed;
    }

    /**
     * Destroys the actor on the server and releases the native
     * handle.
     *
     * <p>This is what the try-with-resources block and the
     * {@code @Cleanup} of JavaCPP call: an actor that goes out of
     * scope leaves the simulation. The destruction is skipped when the
     * actor was already destroyed, and the handle is released either
     * way.</p>
     *
     * <p>An actor the caller does not own — one that comes from
     * {@link World#getActor(long)}, {@link World#getSpectator()} or
     * {@link ActorList#get(int)} — is only released: closing its
     * handle does not remove it from the simulation.</p>
     */
    @Override
    public void close() {
        try {
            if (destroyOnClose && !destroyed) {
                destroy();
            }
        } finally {
            super.close();
        }
    }

    /**
     * Sends a low-level vehicle control command directly to this
     * actor, bypassing the {@link Vehicle} wrapper.
     *
     * <p>Use this overload when the caller holds an {@code Actor}
     * reference (for example, after querying the world with
     * {@link World#getActors()}) and does not want to cast to
     * {@link Vehicle} just to drive the simulation.</p>
     *
     * @param throttle  accelerator pedal position, in {@code [0.0, 1.0]}.
     * @param steer     steering wheel position, in {@code [-1.0, 1.0]}
     *                  where {@code -1.0} is full left and
     *                  {@code 1.0} is full right.
     * @param brake     brake pedal position, in {@code [0.0, 1.0]}.
     * @param handBrake when {@code true}, the hand brake is engaged.
     * @param reverse   when {@code true}, the gearbox is in reverse.
     * @throws CarlaException if the actor is already closed or is not
     *                        a vehicle on the server side.
     */
    public void applyVehicleControl(float throttle, float steer, float brake, boolean handBrake, boolean reverse) {
        handle().ApplyVehicleControl(throttle, steer, brake, handBrake, reverse);
    }

    /**
     * Sends a vehicle control command built from a
     * {@link VehicleControl} builder.
     *
     * <p>Identical to calling
     * {@link #applyVehicleControl(float, float, float, boolean, boolean)}
     * with the values of {@code control}.</p>
     *
     * @param control structured vehicle control; must be non-null.
     * @throws CarlaException          if the actor is already closed
     *                                  or is not a vehicle.
     * @throws IllegalArgumentException if {@code control} is
     *                                  {@code null}.
     */
    public void applyVehicleControl(VehicleControl control) {
        handle().ApplyVehicleControl(
            control.throttle(),
            control.steer(),
            control.brake(),
            control.handBrake(),
            control.reverse());
    }

    /**
     * Releases the underlying native actor handle.
     *
     * <p>Called automatically by {@link #close()}; user code should
     * not invoke this method directly.</p>
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.ActorHandle handle) {
        CarlaNative.DeleteActorHandle(handle);
    }
}
