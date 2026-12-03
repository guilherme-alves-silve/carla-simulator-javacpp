package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

import java.util.ArrayList;

/**
 * DVS camera attached to an actor.
 *
 * <p>The dynamic vision sensor sends a stream of events: every
 * change of brightness of a pixel is an event, with the place, the
 * time and the sign of the change.</p>
 *
 * <p>Batches can be consumed either by polling with
 * {@link #pollEvents(long)} or by registering a listener with
 * {@link #listen(DvsEventListener)} that is invoked from a dedicated
 * daemon thread.</p>
 *
 * <p>The class is {@link AutoCloseable}; closing the sensor destroys
 * it on the server, stops the listener thread and releases the native
 * handle.</p>
 *
 * @see DvsEventArray
 * @see DvsEvent
 * @see DvsEventListener
 */
public final class DvsSensor extends NativeHandle<CarlaNative.DvsSensorHandle> implements IDestroyer {

    private volatile boolean destroyed;
    private volatile boolean listening;
    private Thread listenerThread;
    private static final long LISTENER_JOIN_TIMEOUT_MILLIS = 2_000L;

    DvsSensor(CarlaNative.DvsSensorHandle handle) {
        super(handle);
    }

    /**
     * Returns the unique id of this DVS camera.
     *
     * @return the sensor id; non-negative.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getId() {
        return handle().GetId();
    }

    /**
     * Polls the sensor for the next batch of events, blocking up to
     * the given timeout.
     *
     * @param timeoutMillis maximum time to wait, in milliseconds.
     * @return the next {@link DvsEventArray}, or {@code null} when
     *         the timeout elapses without a new batch.
     * @throws CarlaException if the sensor is already closed.
     */
    public DvsEventArray pollEvents(long timeoutMillis) {
        var batch = handle().PollEvents(timeoutMillis);
        if (batch == null || batch.isNull()) {
            return null;
        }

        try {
            int size = Math.toIntExact(batch.Size());
            double[] raw = new double[size];
            batch.Data().get(raw);
            // The native layer sends four doubles per event: x, y,
            // the timestamp in nanoseconds and the polarity, 1 for a
            // positive event and -1 for a negative one.
            var events = new ArrayList<DvsEvent>(size / 4);
            for (int i = 0; i + 3 < size; i += 4) {
                events.add(new DvsEvent(
                    (int) raw[i],
                    (int) raw[i + 1],
                    Math.round(raw[i + 2]),
                    raw[i + 3] >= 0));
            }
            return new DvsEventArray(
                batch.GetFrame(),
                batch.GetTimestamp(),
                batch.GetWidth(),
                batch.GetHeight(),
                events);
        } finally {
            batch.deallocate(false);
            CarlaNative.DeleteDvsEventArrayHandle(batch);
        }
    }

    /**
     * Starts a background thread that pulls batches of events from
     * the sensor and forwards them to the given listener.
     *
     * @param listener callback invoked once per received batch.
     * @throws CarlaException          if the sensor is already closed,
     *                                  a listener is already running,
     *                                  or {@code listener} is
     *                                  {@code null}.
     */
    public synchronized void listen(DvsEventListener listener) {
        if (listening) {
            throw new CarlaException("DvsSensor is already listening");
        }
        listening = true;
        listenerThread = new Thread(() -> runListener(listener), "carla-dvs-listener-" + getId());
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * Stops the background listener thread started by
     * {@link #listen(DvsEventListener)}.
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
            throw new CarlaException("DvsSensor was already destroyed");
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
     * Releases the underlying native DVS handle.
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.DvsSensorHandle handle) {
        stop();
        handle.deallocate(false);
        CarlaNative.DeleteDvsSensorHandle(handle);
    }

    private void runListener(DvsEventListener listener) {
        while (listening && isOpen()) {
            var batch = pollEvents(250);
            if (batch != null) {
                listener.onEvents(batch);
            }
        }
    }
}
