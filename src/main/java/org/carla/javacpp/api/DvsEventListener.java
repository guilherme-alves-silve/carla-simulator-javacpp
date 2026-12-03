package org.carla.javacpp.api;

/**
 * Callback invoked by a {@link DvsSensor} for every received batch of
 * events.
 *
 * <p>The callback is invoked from a single dedicated daemon thread
 * per sensor. Long-running work should be offloaded to a
 * user-controlled executor, since blocking this thread gates the
 * reception of further batches.</p>
 *
 * @see DvsSensor#listen(DvsEventListener)
 */
@FunctionalInterface
public interface DvsEventListener {

    /**
     * Handles a single batch of DVS events.
     *
     * @param events the batch just received from the server. The
     *               listener may keep a reference to the batch; the
     *               underlying list of events is owned by the
     *               {@code DvsEventArray} record.
     */
    void onEvents(DvsEventArray events);
}
