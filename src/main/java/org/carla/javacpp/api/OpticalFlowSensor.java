package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * Optical flow camera attached to an actor.
 *
 * <p>The camera sends, for every pixel, the displacement of that
 * point on the image plane. It is the vector field that describes
 * the motion of the scene, and it is what an optical flow algorithm
 * consumes.</p>
 *
 * <p>Frames can be consumed either by polling with
 * {@link #pollImage(long)} or by registering a listener with
 * {@link #listen(OpticalFlowImageListener)} that is invoked from a
 * dedicated daemon thread.</p>
 *
 * <p>The class is {@link AutoCloseable}; closing the sensor destroys
 * it on the server, stops the listener thread and releases the native
 * handle.</p>
 *
 * @see OpticalFlowImage
 * @see OpticalFlowImageListener
 */
public final class OpticalFlowSensor extends NativeHandle<CarlaNative.OpticalFlowSensorHandle> implements IDestroyer {

    private volatile boolean destroyed;
    private volatile boolean listening;
    private Thread listenerThread;
    private static final long LISTENER_JOIN_TIMEOUT_MILLIS = 2_000L;

    OpticalFlowSensor(CarlaNative.OpticalFlowSensorHandle handle) {
        super(handle);
    }

    /**
     * Returns the unique id of this optical flow camera.
     *
     * @return the sensor id; non-negative.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getId() {
        return handle().GetId();
    }

    /**
     * Polls the sensor for the next frame, blocking up to the given
     * timeout.
     *
     * @param timeoutMillis maximum time to wait, in milliseconds.
     * @return the next {@link OpticalFlowImage}, or {@code null} when
     *         the timeout elapses without a new frame.
     * @throws CarlaException if the sensor is already closed.
     */
    public OpticalFlowImage pollImage(long timeoutMillis) {
        var image = handle().PollImage(timeoutMillis);
        if (image == null || image.isNull()) {
            return null;
        }

        try {
            int size = Math.toIntExact(image.Size());
            float[] flow = new float[size];
            image.Data().get(flow);
            return new OpticalFlowImage(
                image.GetFrame(),
                image.GetTimestamp(),
                image.GetWidth(),
                image.GetHeight(),
                flow);
        } finally {
            image.deallocate(false);
            CarlaNative.DeleteOpticalFlowImageHandle(image);
        }
    }

    /**
     * Starts a background thread that pulls frames from the sensor
     * and forwards them to the given listener.
     *
     * @param listener callback invoked once per received frame.
     * @throws CarlaException          if the sensor is already closed,
     *                                  a listener is already running,
     *                                  or {@code listener} is
     *                                  {@code null}.
     */
    public synchronized void listen(OpticalFlowImageListener listener) {
        if (listening) {
            throw new CarlaException("OpticalFlowSensor is already listening");
        }
        listening = true;
        listenerThread = new Thread(() -> runListener(listener), "carla-optical-flow-listener-" + getId());
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * Stops the background listener thread started by
     * {@link #listen(OpticalFlowImageListener)}.
     *
     * <p>The method waits for the thread to leave the native poll
     * before it returns: a thread still polling a freed handle is a
     * use after free, and it takes the whole JVM down.</p>
     */
    public void stop() {
        Thread thread;
        synchronized (this) {
            listening = false;
            thread = listenerThread;
            listenerThread = null;
        }
        if (thread != null) {
            thread.interrupt();
            joinListener(thread);
        }
    }

    private void joinListener(Thread thread) {
        if (thread == Thread.currentThread()) {
            return;
        }
        try {
            thread.join(LISTENER_JOIN_TIMEOUT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Destroys the sensor on the server side.
     *
     * @return {@code true} if the server confirmed the destruction.
     * @throws CarlaException if the sensor was already destroyed, or
     *                        if it is already closed on the Java side.
     */
    public synchronized boolean destroy() {
        if (destroyed) {
            throw new CarlaException("OpticalFlowSensor was already destroyed");
        }
        boolean confirmed = handle().Destroy();
        if (confirmed) {
            destroyed = true;
        }
        return confirmed;
    }

    /**
     * Tells whether the sensor was already destroyed on the server.
     *
     * @return {@code true} after a destruction the server confirmed.
     */
    public boolean isDestroyed() {
        return destroyed;
    }

    /**
     * Destroys the sensor on the server and releases the native
     * handle.
     */
    @Override
    public void close() {
        try {
            if (!destroyed) {
                destroy();
            }
        } finally {
            super.close();
        }
    }

    /**
     * Releases the underlying native optical flow handle.
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.OpticalFlowSensorHandle handle) {
        stop();
        handle.deallocate(false);
        CarlaNative.DeleteOpticalFlowSensorHandle(handle);
    }

    private void runListener(OpticalFlowImageListener listener) {
        while (listening && isOpen()) {
            var image = pollImage(250);
            if (image != null) {
                listener.onImage(image);
            }
        }
    }
}
