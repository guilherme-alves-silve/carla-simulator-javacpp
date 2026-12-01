package org.carla.javacpp.api;

import org.bytedeco.javacpp.Pointer;

/**
 * Common base class for every wrapper that holds a single native
 * pointer.
 *
 * <p>The class encapsulates the lifetime management of the
 * underlying {@link Pointer}: it refuses to expose the pointer
 * after the wrapper is closed, validates the pointer at
 * construction time, and delegates the actual native release to
 * the {@link #release(Pointer)} method implemented by each
 * subclass.</p>
 *
 * <p><b>Ownership rule.</b> Every native handle is freed exactly
 * once, by the native {@code Delete*Handle} function: that function
 * performs the single C++ {@code delete} on the handle object. The
 * {@link #release(Pointer)} implementation must therefore call
 * {@link Pointer#deallocate(boolean)} with {@code false} first, to
 * disarm the JavaCPP deallocator, and then call the native
 * {@code Delete*Handle} function of the matching handle type. The
 * {@code deallocate(false)} call removes the pointer from the
 * garbage collector queue without running the deallocator, so the
 * collector can never free the same block a second time; for the
 * handles allocated by JavaCPP itself it is what disarms the
 * deallocator, and for the handles returned by a native function it
 * is a harmless no-op, since no deallocator was ever set for
 * them.</p>
 *
 * <p>Package-private: only the {@code org.carla.javacpp.api}
 * subclasses use this base class, but they expose it indirectly
 * through {@link AutoCloseable}.</p>
 *
 * @param <T> the concrete {@link Pointer} type wrapped by this
 *            handle.
 */
abstract class NativeHandle<T extends Pointer> implements AutoCloseable {

    private T handle;

    NativeHandle(T handle) {
        this.handle = requireHandle(handle);
    }

    /**
     * Returns the underlying native pointer.
     *
     * @return the live native pointer.
     * @throws CarlaException if the handle is already closed.
     */
    final T handle() {
        if (null == handle) {
            throw new CarlaException(getClass().getSimpleName() + " is already closed");
        }
        return handle;
    }

    /**
     * Returns whether {@link #close()} has already been called on
     * this handle.
     *
     * @return {@code true} when the native pointer has been
     *         released, {@code false} otherwise.
     */
    final boolean isOpen() {
        return null != handle;
    }

    /**
     * Closes the handle, releasing the underlying native resource
     * through the subclass <code>release</code> hook.
     *
     * <p>Idempotent: calling {@code close()} more than once is a
     * no-op, and the method is safe to use in try-with-resources
     * blocks.</p>
     *
     * <p>Subclasses may override it to do something before the
     * resource is released: the actors, for instance, destroy the
     * object on the server first. The override has to call
     * {@code super.close()} in a {@code finally} block, so the native
     * memory is released even when the extra work fails.</p>
     */
    @Override
    public void close() {
        if (handle != null) {
            release(handle);
            handle = null;
        }
    }

    /**
     * Releases the underlying native pointer.
     *
     * <p>Implemented by every subclass to release the native
     * resource. The implementation must call
     * {@link Pointer#deallocate(boolean)} with {@code false} to
     * disarm the JavaCPP deallocator, and then call the native
     * {@code Delete*Handle} function of the matching handle type,
     * which performs the single C++ {@code delete}. The native
     * function is the only one that frees the block, so the memory
     * is released exactly once.</p>
     *
     * @param handle the native pointer to release; always non-null
     *               when called from {@link #close()}.
     */
    protected abstract void release(T handle);

    private T requireHandle(T candidate) {
        if (candidate == null || candidate.isNull()) {
            throw new CarlaException("CARLA returned an empty native handle");
        }
        return candidate;
    }
}
