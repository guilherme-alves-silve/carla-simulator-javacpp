package org.carla.javacpp.api;

import java.util.List;

/**
 * A single lane invasion event: the vehicle crossed one or more lane
 * markings.
 *
 * <p>The event is computed by the client, not by the server: the
 * server only holds a placeholder actor, and the client compares the
 * corners of the vehicle from one tick to the next with the map of
 * the town.</p>
 *
 * @param frame     simulation frame id, as reported by the client.
 * @param timestamp simulation timestamp of the event, in seconds
 *                  since the start of the simulation.
 * @param actorId   id of the actor that crossed the line; 0 when the
 *                  actor was already destroyed when the event
 *                  arrived.
 * @param markings  the lane markings that were crossed.
 * @see LaneInvasionSensor#pollEvent(long)
 */
public record LaneInvasionEvent(
    long frame,
    double timestamp,
    long actorId,
    List<LaneMarking> markings
) {
}
