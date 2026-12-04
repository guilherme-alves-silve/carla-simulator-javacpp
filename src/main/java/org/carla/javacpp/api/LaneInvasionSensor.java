package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

import java.util.ArrayList;

/**
 * Lane invasion sensor attached to a vehicle.
 *
 * <p>The sensor fires when the vehicle crosses a lane marking. The
 * crossing is computed by the client: it compares the four corners
 * of the vehicle from one tick to the next with the map of the town,
 * and reports the markings that were crossed.</p>
 *
 * <p>Events can be consumed either by polling with
 * {@link #pollEvent(long)} or by registering a listener with
 * {@link #listen(LaneInvasionListener)} that is invoked from a
 * dedicated daemon thread.</p>
 *
 * <p>The class is {@link AutoCloseable}; closing the sensor destroys
 * it on the server, stops the listener thread and releases the native
 * handle.</p>
 *
 * @see LaneInvasionEvent
 * @see LaneMarking
 * @see LaneInvasionListener
 */
public final class LaneInvasionSensor extends NativeHandle<CarlaNative.LaneInvasionSensorHandle> implements IDestroyer {

    private volatile boolean destroyed;
    private volatile boolean listening;
    private Thread listenerThread;
    private static final long LISTENER_JOIN_TIMEOUT_MILLIS = 2_000L;

    LaneInvasionSensor(CarlaNative.LaneInvasionSensorHandle handle) {
        super(handle);
    }

    /**
     * Returns the unique id of this lane invasion sensor.
     *
     * @return the sensor id; non-negative.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getId() {
        return handle().GetId();
    }
    /**
     * Returns how many times the callback of the client fired.
     *
     * <p>The lane invasion sensor is computed by the client, not by
     * the server: the actor of the server is a placeholder. This
     * counter says how many times the client called back with a new
     * frame, and it tells a sensor that does not work from a sensor
     * that simply did not see a crossing.</p>
     *
     * @return the number of callbacks; zero when the sensor never
     *         fired.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getCallbackCount() {
        return handle().GetCallbackCount();
    }

    /**
     * Returns how many lane markings were crossed so far.
     *
     * @return the number of markings of every event of the sensor.
     * @throws CarlaException if the sensor is already closed.
     */
    public long getCrossedMarkingCount() {
        return handle().GetCrossedMarkingCount();
    }

    /**
     * Polls the sensor for the next event, blocking up to the given
     * timeout.
     *
     * @param timeoutMillis maximum time to wait, in milliseconds.
     * @return the next {@link LaneInvasionEvent}, or {@code null}
     *         when the timeout elapses without a new event.
     * @throws CarlaException if the sensor is already closed.
     */
    public LaneInvasionEvent pollEvent(long timeoutMillis) {
        var event = handle().PollEvent(timeoutMillis);
        if (event == null || event.isNull()) {
            return null;
        }

        try {
            int size = Math.toIntExact(event.Size());
            double[] raw = new double[size];
            event.Data().get(raw);
            // The native layer sends four doubles per marking: the
            // type, the color, the bit field of the lane change and
            // the width.
            var markings = new ArrayList<LaneMarking>(size / 4);
            for (int i = 0; i + 3 < size; i += 4) {
                markings.add(new LaneMarking(
                    LaneMarking.Type.fromValue((int) raw[i]),
                    LaneMarking.Color.fromValue((int) raw[i + 1]),
                    LaneMarking.LaneChange.fromValue((int) raw[i + 2]),
                    raw[i + 3]));
            }
            return new LaneInvasionEvent(
                event.GetFrame(),
                event.GetTimestamp(),
                event.GetActorId(),
                markings);
        } finally {
            event.deallocate(false);
            CarlaNative.DeleteLaneInvasionEventHandle(event);
        }
    }

    /**
     * Starts a background thread that pulls events from the sensor
     * and forwards them to the given listener.
     *
     * @param listener callback invoked once per received event.
     * @throws CarlaException          if the sensor is already closed,
     *                                  a listener is already running,
     *                                  or {@code listener} is
     *                                  {@code null}.
     */
    public synchronized void listen(LaneInvasionListener listener) {
        if (listening) {
            throw new CarlaException("LaneInvasionSensor is already listening");
        }
        listening = true;
        listenerThread = new Thread(() -> runListener(listener), "carla-lane-invasion-listener-" + getId());
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * Stops the background listener thread started by
     * {@link #listen(LaneInvasionListener)}.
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
            throw new CarlaException("LaneInvasionSensor was already destroyed");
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
     * Releases the underlying native lane invasion handle.
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.LaneInvasionSensorHandle handle) {
        stop();
        handle.deallocate(false);
        CarlaNative.DeleteLaneInvasionSensorHandle(handle);
    }

    private void runListener(LaneInvasionListener listener) {
        while (listening && isOpen()) {
            var event = pollEvent(250);
            if (event != null) {
                listener.onEvent(event);
            }
        }
    }
}
