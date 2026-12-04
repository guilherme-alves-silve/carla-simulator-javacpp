package org.carla.javacpp.api;

import java.io.IOException;

/**
 * Contract of the wrappers whose object lives on the server and has
 * to be destroyed there explicitly.
 *
 * <p>The Python client of CARLA has the same split: {@code actor.destroy()}
 * removes the actor from the simulation, and dropping the reference
 * only frees the local object. The Java facade mirrors it, and closes
 * the gap that the language leaves open: {@link #close()} destroys
 * the object on the server before it releases the native handle, so a
 * try-with-resources block or the {@code @Cleanup} of JavaCPP leaves
 * the simulation clean.</p>
 *
 * <pre>
 * try (var vehicle = world.spawnVehicle(blueprint, transform)) {
 *     // ... drive it ...
 * }
 * // the vehicle is destroyed on the server and the handle released
 * </pre>
 *
 * <p>The order of the two calls is not negotiable: once the handle is
 * closed, the native pointer is gone and {@link #destroy()} can no
 * longer reach the server. That is why {@link #close()} does the
 * destruction itself, and why {@link #destroy()} refuses to destroy
 * an object that was already destroyed.</p>
 *
 * @see Actor#destroy()
 */
public interface IDestroyer extends AutoCloseable {

    /**
     * Destroys the object on the server.
     *
     * @return {@code true} if the server confirmed the destruction,
     *         {@code false} if the object was already invalid on the
     *         server side.
     * @throws CarlaException if the object was already destroyed.
     */
    boolean destroy();

    /**
     * Tells whether the object was already destroyed on the server.
     *
     * @return {@code true} after a confirmed destruction.
     */
    boolean isDestroyed();

    /**
     * Releases the native handle of the object.
     *
     * <p>The declaration narrows the one of {@link AutoCloseable}: the
     * handle is a native pointer, and releasing it does not perform
     * any input or output that can fail with an {@link IOException}.</p>
     *
     * @throws IOException if the handle cannot be released.
     */
    @Override
    void close() throws IOException;

    /**
     * Destroys the object on the server and releases the native
     * handle, in the only order that works.
     *
     * <p>It is what {@link #close()} does; the name says it out loud
     * for the call sites where the destruction is the point.</p>
     */
    default void destroyAndClose() {
        try {
            close();
        } catch (IOException e) {
            throw new CarlaException("failed to release the native handle", e);
        }
    }
}
