package org.carla.javacpp.api;

/**
 * Callback invoked by a {@link LaneInvasionSensor} for every received
 * event.
 *
 * <p>The callback is invoked from a single dedicated daemon thread
 * per sensor. Long-running work should be offloaded to a
 * user-controlled executor, since blocking this thread gates the
 * reception of further events.</p>
 *
 * @see LaneInvasionSensor#listen(LaneInvasionListener)
 */
@FunctionalInterface
public interface LaneInvasionListener {

    /**
     * Handles a single lane invasion event.
     *
     * @param event the event just received. The listener may keep a
     *              reference to the event; the value is immutable.
     */
    void onEvent(LaneInvasionEvent event);
}
