package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

import java.util.ArrayList;

/**
 * RADAR sensor attached to an actor.
 *
 * <p>The radar sweeps a cone around itself and reports the objects
 * it finds: the distance, the direction and the radial speed of
 * each one of them.</p>
 *
 * <p>Measurements can be consumed either by polling with
 * {@link #pollMeasurement(long)} or by registering a listener with
 * {@link #listen(RadarMeasurementListener)} that is invoked from a
 * dedicated daemon thread.</p>
 *
 * <p>The class is {@link AutoCloseable}; closing the sensor destroys
 * it on the server, stops the listener thread and releases the native
 * handle.</p>
 *
 * @see RadarMeasurement
 * @see RadarDetection
 * @see RadarMeasurementListener
 */
public final class RadarSensor extends NativeHandle<CarlaNative.RadarSensorHandle> implements IDestroyer {

    private volatile boolean destroyed;
    private volatile boolean listening;
    private Thread listenerThread;
    private static final long LISTENER_JOIN_TIMEOUT_MILLIS = 2_000L;

    RadarSensor(CarlaNative.RadarSensorHandle handle) {
        super(handle);
    }

    /**
     * Returns the unique id of this radar sensor.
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
     * <p>Each call returns a single measurement; successive calls
     * return successive measurements. If no measurement is produced
     * within the timeout, {@code null} is returned.</p>
     *
     * @param timeoutMillis maximum time to wait, in milliseconds.
     * @return the next {@link RadarMeasurement}, or {@code null}
     *         when the timeout elapses without a new measurement.
     * @throws CarlaException if the sensor is already closed.
     */
    public RadarMeasurement pollMeasurement(long timeoutMillis) {
        var measurement = handle().PollMeasurement(timeoutMillis);
        if (measurement == null || measurement.isNull()) {
            return null;
        }

        try {
            int size = Math.toIntExact(measurement.Size());
            float[] raw = new float[size];
            measurement.Data().get(raw);
            // The server sends four floats per detection: the radial
            // velocity, the azimuth, the altitude and the depth.
            var detections = new ArrayList<RadarDetection>(size / 4);
            for (int i = 0; i + 3 < size; i += 4) {
                detections.add(new RadarDetection(raw[i], raw[i + 1], raw[i + 2], raw[i + 3]));
            }
            return new RadarMeasurement(
                measurement.GetFrame(),
                measurement.GetTimestamp(),
                detections);
        } finally {
            measurement.deallocate(false);
            CarlaNative.DeleteRadarMeasurementHandle(measurement);
        }
    }

    /**
     * Starts a background thread that pulls measurements from the
     * sensor and forwards them to the given listener.
     *
     * <p>The listener is invoked from a single dedicated daemon
     * thread named {@code carla-radar-listener-<id>}; the thread is
     * stopped by {@link #stop()}, by {@link #close()}, or when the
     * sensor is destroyed on the server side. Calling {@code listen}
     * while a previous listener is still active throws
     * {@link CarlaException}.</p>
     *
     * @param listener callback invoked once per received measurement.
     * @throws CarlaException          if the sensor is already closed,
     *                                  a listener is already running,
     *                                  or {@code listener} is
     *                                  {@code null}.
     */
    public synchronized void listen(RadarMeasurementListener listener) {
        if (listening) {
            throw new CarlaException("RadarSensor is already listening");
        }
        listening = true;
        listenerThread = new Thread(() -> runListener(listener), "carla-radar-listener-" + getId());
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * Stops the background listener thread started by
     * {@link #listen(RadarMeasurementListener)}.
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
            throw new CarlaException("RadarSensor was already destroyed");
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
     * Releases the underlying native radar handle.
     *
     * <p>Stops the listener thread first so the background loop
     * exits before the native resource is freed.</p>
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.RadarSensorHandle handle) {
        stop();
        handle.deallocate(false);
        CarlaNative.DeleteRadarSensorHandle(handle);
    }

    private void runListener(RadarMeasurementListener listener) {
        while (listening && isOpen()) {
            var measurement = pollMeasurement(250);
            if (measurement != null) {
                listener.onMeasurement(measurement);
            }
        }
    }
}
