package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * GNSS sensor attached to an actor.
 *
 * <p>The sensor sends one measurement per tick: where the vehicle
 * is on the Earth, in geodetic coordinates.</p>
 *
 * <p>Measurements can be consumed either by polling with
 * {@link #pollMeasurement(long)} or by registering a listener with
 * {@link #listen(GnssMeasurementListener)} that is invoked from a
 * dedicated daemon thread.</p>
 *
 * <p>The class is {@link AutoCloseable}; closing the sensor destroys
 * it on the server, stops the listener thread and releases the native
 * handle.</p>
 *
 * @see GnssMeasurement
 * @see GnssMeasurementListener
 */
public final class GnssSensor extends NativeHandle<CarlaNative.GnssSensorHandle> implements IDestroyer {

    private volatile boolean destroyed;
    private volatile boolean listening;
    private Thread listenerThread;
    private static final long LISTENER_JOIN_TIMEOUT_MILLIS = 2_000L;

    GnssSensor(CarlaNative.GnssSensorHandle handle) {
        super(handle);
    }

    /**
     * Returns the unique id of this GNSS sensor.
     *
     * @return the sensor id; non-negative.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getId() {
        return handle().GetId();
    }

    /**
     * Polls the sensor for the next measurement, blocking up to the
     * given timeout.
     *
     * @param timeoutMillis maximum time to wait, in milliseconds.
     * @return the next {@link GnssMeasurement}, or {@code null} when
     *         the timeout elapses without a new measurement.
     * @throws CarlaException if the sensor is already closed.
     */
    public GnssMeasurement pollMeasurement(long timeoutMillis) {
        var measurement = handle().PollMeasurement(timeoutMillis);
        if (measurement == null || measurement.isNull()) {
            return null;
        }

        try {
            return new GnssMeasurement(
                measurement.GetFrame(),
                measurement.GetTimestamp(),
                measurement.GetLatitude(),
                measurement.GetLongitude(),
                measurement.GetAltitude());
        } finally {
            measurement.deallocate(false);
            CarlaNative.DeleteGnssMeasurementHandle(measurement);
        }
    }

    /**
     * Starts a background thread that pulls measurements from the
     * sensor and forwards them to the given listener.
     *
     * @param listener callback invoked once per received measurement.
     * @throws CarlaException          if the sensor is already closed,
     *                                  a listener is already running,
     *                                  or {@code listener} is
     *                                  {@code null}.
     */
    public synchronized void listen(GnssMeasurementListener listener) {
        if (listening) {
            throw new CarlaException("GnssSensor is already listening");
        }
        listening = true;
        listenerThread = new Thread(() -> runListener(listener), "carla-gnss-listener-" + getId());
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * Stops the background listener thread started by
     * {@link #listen(GnssMeasurementListener)}.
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
            throw new CarlaException("GnssSensor was already destroyed");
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
     * Releases the underlying native GNSS handle.
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.GnssSensorHandle handle) {
        stop();
        handle.deallocate(false);
        CarlaNative.DeleteGnssSensorHandle(handle);
    }

    private void runListener(GnssMeasurementListener listener) {
        while (listening && isOpen()) {
            var measurement = pollMeasurement(250);
            if (measurement != null) {
                listener.onMeasurement(measurement);
            }
        }
    }
}
