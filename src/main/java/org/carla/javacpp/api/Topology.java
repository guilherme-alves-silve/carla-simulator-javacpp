package org.carla.javacpp.api;

import java.util.ArrayList;
import java.util.List;

/**
 * The topology of the road network of a {@link MapTopology}.
 *
 * <p>The topology is the list of consecutive waypoint pairs of every
 * road segment of the map: each pair holds the waypoint that comes
 * before and the waypoint that comes after one step along a lane. It
 * is exactly the data a route planner needs to build its graph, and
 * it is fetched with a single round trip to the server — expanding
 * the graph waypoint by waypoint would cost one call per node.</p>
 *
 * <p>The class is {@link AutoCloseable}: closing it releases the
 * waypoints it created.</p>
 *
 * @see MapTopology#getTopology()
 */
public final class Topology implements AutoCloseable {

    private final List<Waypoint> waypoints;
    private final List<Segment> segments;

    /**
     * One segment of the road network: the waypoint that comes
     * before and the waypoint that comes after.
     *
     * @param previous the waypoint at the beginning of the segment.
     * @param next     the waypoint at the end of the segment.
     */
    public record Segment(Waypoint previous, Waypoint next) {
        public Segment {
            if (previous == null || next == null) {
                throw new IllegalArgumentException("The waypoints of a segment cannot be null");
            }
        }
    }

    Topology(org.carla.javacpp.binding.CarlaNative.TopologyHandle handle) {
        if (handle == null || handle.isNull()) {
            throw new CarlaException("CARLA returned an empty topology");
        }
        var waypoints = new ArrayList<Waypoint>();
        try {
            var size = Math.toIntExact(handle.Size());
            var segments = new ArrayList<Segment>(size);
            for (int i = 0; i < size; i++) {
                var previous = handle.GetPrevious(i);
                var next = handle.GetNext(i);
                if (previous == null || previous.isNull() || next == null || next.isNull()) {
                    continue;
                }
                var previousWaypoint = new Waypoint(previous);
                var nextWaypoint = new Waypoint(next);
                waypoints.add(previousWaypoint);
                waypoints.add(nextWaypoint);
                segments.add(new Segment(previousWaypoint, nextWaypoint));
            }
            this.waypoints = waypoints;
            this.segments = List.copyOf(segments);
        } finally {
            handle.deallocate(false);                                           // disarm the JavaCPP deallocator, do not free
            org.carla.javacpp.binding.CarlaNative.DeleteTopologyHandle(handle); // performs the single C++ delete
        }
    }

    /**
     * @return the segments of the road network, in the order the
     *         server reported them.
     */
    public List<Segment> segments() {
        return segments;
    }

    /**
     * @return the number of segments of the road network.
     */
    public int size() {
        return segments.size();
    }

    /**
     * Releases the waypoints of the topology.
     *
     * <p>The waypoints of a segment belong to the topology: closing
     * it invalidates them.</p>
     */
    @Override
    public void close() {
        for (var waypoint : waypoints) {
            waypoint.close();
        }
        waypoints.clear();
    }
}
