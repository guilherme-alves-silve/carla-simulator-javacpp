package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * LIDAR sensor attached to an actor.
 *
 * <p>The sensor streams point clouds representing the surrounding
 * 3D scene. Each point carries an intensity value in addition to
 * its {@code (x, y, z)} coordinates. Measurements can be consumed
 * either by polling with {@link #pollMeasurement(long)} or by
 * registering a listener with
 * {@link #listen(LidarMeasurementListener)} that is invoked from a
 * dedicated daemon thread.</p>
 *
 * <p>The class is {@link AutoCloseable}; closing the sensor destroys
 * it on the server, stops the listener thread and releases the native
 * handle. A sensor that goes out of scope does not stay behind as a
 * ghost.</p>
 *
 * @see LidarMeasurement
 * @see LidarMeasurementListener
 * @see LidarSensorOptions
 */
public final class LidarSensor extends NativeHandle<CarlaNative.LidarSensorHandle> implements IDestroyer {

    private volatile boolean destroyed;
    private volatile boolean listening;
    private Thread listenerThread;
    private static final long LISTENER_JOIN_TIMEOUT_MILLIS = 2_000L;

    LidarSensor(CarlaNative.LidarSensorHandle handle) {
        super(handle);
    }

    /**
     * Returns the unique id of this LIDAR sensor.
     *
     * @return the sensor id; non-negative.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getId() {
        return handle().GetId();
    }

    /**
     * Polls the sensor for the next point cloud, blocking up to the
     * given timeout.
     *
     * <p>Each call returns a single cloud; successive calls return
     * successive clouds. If no cloud is produced within the
     * timeout, {@code null} is returned.</p>
     *
     * @param timeoutMillis maximum time to wait, in milliseconds.
     *                      Must be non-negative.
     * @return the next {@link LidarMeasurement}, or {@code null}
     *         when the timeout elapses without a new cloud.
     * @throws CarlaException if the sensor is already closed.
     */
    public LidarMeasurement pollMeasurement(long timeoutMillis) {
        var measurement = handle().PollMeasurement(timeoutMillis);
        if (measurement == null || measurement.isNull()) {
            return null;
        }

        try {
            int size = Math.toIntExact(measurement.Size());
            float[] points = new float[size];
            measurement.Data().get(points);
            return new LidarMeasurement(
                measurement.GetFrame(),
                measurement.GetTimestamp(),
                measurement.GetHorizontalAngle(),
                measurement.GetChannelCount(),
                points);
        } finally {
            measurement.deallocate(false);                         // disarm the JavaCPP deallocator, do not free
            CarlaNative.DeleteLidarMeasurementHandle(measurement); // performs the single C++ delete
        }
    }

    /**
     * Starts a background thread that pulls measurements from the
     * sensor and forwards them to the given listener.
     *
     * <p>The listener is invoked from a single dedicated daemon
     * thread named {@code carla-lidar-listener-<id>}; the thread is
     * stopped by {@link #stop()}, by {@link #close()}, or when the
     * sensor is destroyed on the server side. Calling
     * {@code listen} while a previous listener is still active
     * throws {@link CarlaException}.</p>
     *
     * @param listener callback invoked once per received
     *                 measurement; must be non-null. The callback
     *                 runs on a background thread and must not
     *                 block indefinitely, since it gates the
     *                 reception of further clouds.
     * @throws CarlaException          if the sensor is already
     *                                  closed, a listener is already
     *                                  running, or {@code listener}
     *                                  is {@code null}.
     */
    public synchronized void listen(LidarMeasurementListener listener) {
        if (listening) {
            throw new CarlaException("LidarSensor is already listening");
        }
        listening = true;
        listenerThread = new Thread(() -> runListener(listener), "carla-lidar-listener-" + getId());
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * Stops the background listener thread started by
     * {@link #listen(LidarMeasurementListener)}.
     *
     * <p>This method is idempotent: calling it when no listener is
     * running is a no-op.</p>
     *
     * <p>The method waits for the thread to leave the native poll before
     * it returns. The thread is blocked inside the native poll, and an
     * interrupt does not wake a thread that waits in native code: the
     * native wait has a timeout, so the thread leaves the poll on its
     * own, but only after the wait. The join is what makes it safe to
     * free the native handle right after — a thread still polling a
     * freed handle is a use after free, and it takes the whole JVM
     * down.</p>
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

    /**
     * Waits for the listener thread to leave the native poll.
     *
     * @param thread the listener thread to wait for.
     */
    private void joinListener(Thread thread) {
        if (thread == Thread.currentThread()) {
            // the callback closed its own sensor: it cannot wait for itself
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
     * <p><b>A sensor is destroyed once.</b> Calling this method on a
     * sensor that was already destroyed raises {@link CarlaException}:
     * there is nothing left to destroy, and the caller has to know
     * that the second attempt did not happen.</p>
     *
     * @return {@code true} if the server confirmed the destruction,
     *         {@code false} if the sensor was already invalid.
     * @throws CarlaException if the sensor was already destroyed, or
     *                        if it is already closed on the Java side.
     */
    public synchronized boolean destroy() {
        if (destroyed) {
            throw new CarlaException("LidarSensor was already destroyed");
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
     *
     * <p>This is what the try-with-resources block and the
     * {@code @Cleanup} of JavaCPP call: a sensor that goes out of
     * scope leaves the simulation. The destruction is skipped when the
     * sensor was already destroyed, and the handle is released either
     * way.</p>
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
     * Releases the underlying native LIDAR handle.
     *
     * <p>Stops the listener thread first so the background loop
     * exits before the native resource is freed.</p>
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.LidarSensorHandle handle) {
        stop();
        handle.deallocate(false);                    // disarm the JavaCPP deallocator, do not free
        CarlaNative.DeleteLidarSensorHandle(handle); // performs the single C++ delete
    }

    private void runListener(LidarMeasurementListener listener) {
        while (listening && isOpen()) {
            var measurement = pollMeasurement(250);
            if (measurement != null) {
                listener.onMeasurement(measurement);
            }
        }
    }
}
