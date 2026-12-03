package org.carla.javacpp.agents.navigation;

import org.carla.javacpp.api.Location;
import org.carla.javacpp.api.MapTopology;
import org.carla.javacpp.api.Waypoint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Global route planner that finds shorter paths on the road network
 * of a CARLA {@link MapTopology}.
 *
 * <p>Java reimplementation of the algorithm described in
 * {@code agents/navigation/global_route_planner.py} from CARLA
 * 0.9.16 (Copyright (c) 2017 Computer Vision Center at the
 * Universitat Autonoma de Barcelona, MIT License). The original
 * algorithm is from the CARLA team; this clean-room reimplementation
 * uses idiomatic Java (records, {@link AutoCloseable},
 * {@link java.util} collections) and is itself licensed under the
 * Apache License 2.0.</p>
 *
 * <p>Reference:
 * <a href="https://github.com/carla-simulator/carla/blob/0.9.16/PythonAPI/carla/agents/navigation/global_route_planner.py">
 * carla/agents/navigation/global_route_planner.py</a></p>
 *
 * <p><b>Graph.</b> The graph is built once, from the topology of the
 * road network that the server returns in a single call
 * ({@link MapTopology#getTopology()}): each topology segment is a directed
 * edge between two consecutive waypoints. Expanding the graph on
 * demand, waypoint by waypoint, would cost a round trip to the
 * server per node -- unworkable on a real map. The search, on the
 * other hand, is entirely local: {@link RouteSearcher#aStar} with
 * the straight-line distance as the heuristic (admissible, so the
 * result is optimal).</p>
 *
 * <p><b>Node identity.</b> The key of a node is the position of the
 * waypoint in the network ({@code roadId}, {@code sectionId},
 * {@code laneId} and the distance along the lane) and not the
 * identity of the Java object: every native call returns a new
 * wrapper for the same physical waypoint, and a graph indexed by
 * object identity would never close the loop.</p>
 *
 * <p>The {@link MapTopology} received in the constructor is only
 * <em>borrowed</em> -- the planner does not call
 * {@link MapTopology#close()} on it; that responsibility stays with whoever
 * created it. Call {@link #close()} to release the planner's internal
 * resources; the call is idempotent.</p>
 */
public final class GlobalRoutePlanner implements AutoCloseable {

    /**
     * Maneuver annotation associated with each step of a planned
     * route. Mirrors the {@code RoadOption} enum in Python in
     * {@code global_route_planner.py}.
     */
    public enum RoadOption {
        /** Invalid option (typically the first entry of a route). */
        VOID,
        /** Left turn at a junction. */
        LEFT,
        /** Right turn at a junction. */
        RIGHT,
        /** Go straight ahead at a junction. */
        STRAIGHT,
        /** Continue on the same lane. */
        LANEFOLLOW,
        /** Change to the adjacent lane on the left (no junction). */
        CHANGELANELEFT,
        /** Change to the adjacent lane on the right (no junction). */
        CHANGELANERIGHT
    }

    /**
     * A step of a planned route: a waypoint and the maneuver the
     * agent must perform to reach it from the previous step.
     */
    public record RouteEntry(Waypoint waypoint, RoadOption roadOption) {
        public RouteEntry {
            Objects.requireNonNull(waypoint, "waypoint");
            Objects.requireNonNull(roadOption, "roadOption");
        }
    }

    /**
     * Threshold, in degrees, between the origin heading and the
     * destination heading for the turn to be considered a real turn.
     * Below it, the maneuver at a junction is
     * {@link RoadOption#STRAIGHT}.
     */
    private static final double TURN_THRESHOLD_DEGREES = 35.0;

    /**
     * Identity of a waypoint in the road network.
     *
     * @param roadId    id of the road.
     * @param sectionId id of the road section.
     * @param laneId    id of the lane (signed).
     * @param distance  distance along the lane, in micrometers
     *                  (an integer, so that the comparison is exact).
     */
    private record NodeKey(int roadId, int sectionId, int laneId, long distance)
            implements Comparable<NodeKey> {

        @Override
        public int compareTo(NodeKey other) {
            int result = Integer.compare(roadId, other.roadId);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(sectionId, other.sectionId);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(laneId, other.laneId);
            if (result != 0) {
                return result;
            }
            return Long.compare(distance, other.distance);
        }
    }

    /**
     * A node of the route graph.
     *
     * @param key      identity of the node.
     * @param waypoint waypoint of the node (borrowed from the
     *                 topology).
     * @param location location of the node in the world.
     */
    private record Node(NodeKey key, Waypoint waypoint, Location location) {}

    /**
     * A directed edge of the graph.
     *
     * @param to   key of the destination node.
     * @param cost cost of the edge, in meters.
     */
    private record Edge(NodeKey to, double cost) {}

    private final MapTopology map;
    private final double samplingResolution;
    private Graph graph;
    private boolean closed;

    /**
     * Builds a planner over {@code map}. The graph of the road
     * network is built on the first call to
     * {@link #traceRoute(Location, Location)}, so that building the
     * planner does not depend on the server.
     *
     * @param map                the map to plan on
     *                           (borrowed, not closed)
     * @param samplingResolution route sampling resolution, in
     *                           meters; must be &gt; 0
     * @throws NullPointerException     if {@code map} is null
     * @throws IllegalArgumentException if {@code samplingResolution}
     *                                  is not strictly positive
     */
    public GlobalRoutePlanner(MapTopology map, double samplingResolution) {
        Objects.requireNonNull(map, "map");
        if (!(samplingResolution > 0.0)) {
            throw new IllegalArgumentException(
                "samplingResolution must be > 0, got: " + samplingResolution);
        }
        this.map = map;
        this.samplingResolution = samplingResolution;
    }

    /**
     * Convenience constructor with CARLA's default sampling
     * resolution ({@code 2.0} meters).
     */
    public GlobalRoutePlanner(MapTopology map) {
        this(map, 2.0);
    }

    /**
     * Returns the sampling resolution, in meters, used for the
     * planned route.
     */
    public double getSamplingResolution() {
        return samplingResolution;
    }

    /**
     * Traces a route from {@code origin} to {@code destination},
     * annotating each step with the maneuver the agent must perform
     * to reach the next waypoint.
     *
     * <p>The first entry of the list always has
     * {@link RoadOption#VOID}; the following entries describe the
     * maneuver from the previous waypoint.</p>
     *
     * <p>The returned waypoints belong to the planner: close it when
     * you no longer need them.</p>
     *
     * @param origin      start location (projected onto the closest
     *                    road)
     * @param destination target location (projected onto the closest
     *                    road)
     * @return the planned route, in order; an empty list if no path
     *         was found
     * @throws NullPointerException if any argument is null
     */
    public List<RouteEntry> traceRoute(Location origin, Location destination) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(destination, "destination");

        Waypoint start = findClosestWaypoint(origin);
        Waypoint goal = findClosestWaypoint(destination);
        if (start == null || goal == null) {
            return List.of();
        }
        if (start == goal) {
            return List.of(new RouteEntry(start, RoadOption.VOID));
        }

        var roadGraph = graph();
        if (roadGraph == null) {
            return List.of();
        }
        var startNode = roadGraph.closestTo(start);
        var goalNode = roadGraph.closestTo(goal);
        if (startNode == null || goalNode == null) {
            return List.of();
        }

        RouteSearcher<NodeKey> searcher = new RouteSearcher<>();
        RouteSearcher.SearchResult<NodeKey> result = searcher.aStar(
            startNode.key(),
            goalNode.key(),
            roadGraph::successors,
            roadGraph::cost,
            (from, to) -> roadGraph.straightLineDistance(from, to));

        if (!result.isFound()) {
            return List.of();
        }

        List<RouteEntry> route = new ArrayList<>(result.path().size());
        List<NodeKey> path = result.path();
        for (int i = 0; i < path.size(); i++) {
            var node = roadGraph.node(path.get(i));
            if (node == null) {
                continue;
            }
            RoadOption option = (i == 0)
                ? RoadOption.VOID
                : classifyManeuver(roadGraph.node(path.get(i - 1)).waypoint(), node.waypoint());
            route.add(new RouteEntry(node.waypoint(), option));
        }
        // TODO: Check if it's necessary, to me, look redundant
        return List.copyOf(route);
    }

    /**
     * Releases the internal resources of the planner. It does
     * <b>not</b> close the borrowed {@link MapTopology} -- that responsibility
     * stays with whoever created it. The call is idempotent.
     */
    @Override
    public void close() {
        if (graph != null) {
            graph.close();
            graph = null;
        }
        closed = true;
    }

    /**
     * Tells whether the planner has already been closed.
     */
    public boolean isClosed() {
        return closed;
    }

    // ---- package-private helpers (directly testable) ---------------

    /**
     * Returns the waypoint of the road network closest to
     * {@code location}, or {@code null} if no waypoint is found.
     */
    Waypoint findClosestWaypoint(Location location) {
        return map.getWaypoint(location, /* projectToRoad */ true);
    }

    /**
     * Returns all reachable (waypoint, maneuver) pairs in one
     * "step" from {@code from}. The successor set has up to three
     * directions:
     * <ol>
     *   <li>forward on the current lane
     *       ({@code from.next(samplingResolution)})</li>
     *   <li>adjacent lane on the left ({@code from.getLeft()}) --
     *       {@code null} if it does not exist</li>
     *   <li>adjacent lane on the right ({@code from.getRight()}) --
     *       {@code null} if it does not exist</li>
     * </ol>
     * Each successor is classified by
     * {@link #classifyManeuver(Waypoint, Waypoint)}.
     */
    List<RouteEntry> successorEntries(Waypoint from) {
        List<RouteEntry> entries = new ArrayList<>(3);
        for (Waypoint candidate : successorWaypoints(from)) {
            entries.add(new RouteEntry(candidate, classifyManeuver(from, candidate)));
        }
        return entries;
    }

    /**
     * Classifies the maneuver from {@code from} to {@code to}.
     *
     * <p>Decision tree:
     * <ol>
     *   <li>{@code from == to} (the same instance) ->
     *       {@link RoadOption#VOID}</li>
     *   <li>either of the two is at a junction
     *       ({@link Waypoint#isJunction()}) -> {@link RoadOption#LEFT},
     *       {@link RoadOption#RIGHT} or
     *       {@link RoadOption#STRAIGHT}, depending on the turn between
     *       the headings</li>
     *   <li>{@code from.getLaneId() == to.getLaneId()} ->
     *       {@link RoadOption#LANEFOLLOW}</li>
     *   <li>otherwise -> {@link RoadOption#CHANGELANELEFT} /
     *       {@link RoadOption#CHANGELANERIGHT}, depending on the
     *       lateral offset</li>
     * </ol>
     */
    RoadOption classifyManeuver(Waypoint from, Waypoint to) {
        if (from == to) {
            return RoadOption.VOID;
        }
        if (from.isJunction() || to.isJunction()) {
            return classifyTurn(from, to);
        }
        if (from.getLaneId() == to.getLaneId()) {
            return RoadOption.LANEFOLLOW;
        }
        Double lateral = lateralOffset(from, to);
        if (lateral == null) {
            // No geometry available: decide by the lane identifier.
            //
            // CARLA numbers the lanes of a carriageway from the centre
            // line outwards, so the adjacent lane on the right always has
            // a larger absolute identifier. The sign only tells which
            // direction of the road the carriageway runs, and it flips
            // from one road to the next: comparing the raw identifiers
            // ("to > from") classifies the lane change backwards on every
            // road whose lanes are negative.
            boolean toTheRight =
                Math.abs(to.getLaneId()) > Math.abs(from.getLaneId());
            return toTheRight
                ? RoadOption.CHANGELANERIGHT
                : RoadOption.CHANGELANELEFT;
        }
        return lateral > 0.0 ? RoadOption.CHANGELANERIGHT : RoadOption.CHANGELANELEFT;
    }

    // ---- graph -----------------------------------------------------

    /**
     * Returns the graph of the road network, building it on the
     * first call.
     *
     * @return the graph, or {@code null} when the server did not
     *         return the topology.
     */
    private Graph graph() {
        if (graph == null) {
            graph = Graph.build(map);
        }
        return graph;
    }

    /**
     * The graph of the road network, built from the topology
     * returned by the server.
     */
    private static final class Graph implements AutoCloseable {

        private final java.util.Map<NodeKey, Node> nodes;
        private final java.util.Map<NodeKey, List<Edge>> outgoing;
        private final java.util.Map<LaneKey, List<NodeKey>> byLane;
        private final org.carla.javacpp.api.Topology topology;

        private Graph(java.util.Map<NodeKey, Node> nodes,
                      java.util.Map<NodeKey, List<Edge>> outgoing,
                      java.util.Map<LaneKey, List<NodeKey>> byLane,
                      org.carla.javacpp.api.Topology topology) {
            this.nodes = nodes;
            this.outgoing = outgoing;
            this.byLane = byLane;
            this.topology = topology;
        }

        /**
         * Lane key: identifies the stretch of road where a waypoint
         * is, ignoring the distance along it.
         */
        private record LaneKey(int roadId, int sectionId, int laneId) {}

        /**
         * Builds the graph from the map topology.
         */
        static Graph build(MapTopology map) {
            var topology = map.getTopology();
            var nodes = new LinkedHashMap<NodeKey, Node>();
            var outgoing = new HashMap<NodeKey, List<Edge>>();
            var byLane = new HashMap<LaneKey, List<NodeKey>>();

            for (var segment : topology.segments()) {
                var previous = nodeOf(segment.previous(), nodes);
                var next = nodeOf(segment.next(), nodes);
                if (null == previous || null == next || previous.key().equals(next.key())) {
                    continue;
                }
                var cost = distance(previous.location(), next.location());
                outgoing.computeIfAbsent(previous.key(), key -> new ArrayList<>())
                        .add(new Edge(next.key(), cost));
            }

            // the lane change edges: the neighbor waypoint on the
            // left and the one on the right, at the same position on
            // the lane. The neighbors are collected first, because
            // the search may include waypoints that are not yet in
            // the graph.
            var laneChanges = new ArrayList<LaneChange>();
            for (var node : nodes.values()) {
                var left = node.waypoint().getLeft();
                if (left != null) {
                    laneChanges.add(new LaneChange(node, left));
                }
                var right = node.waypoint().getRight();
                if (right != null) {
                    laneChanges.add(new LaneChange(node, right));
                }
            }
            for (var change : laneChanges) {
                addLaneChange(change, nodes, outgoing);
            }

            for (var node : nodes.values()) {
                byLane.computeIfAbsent(laneKeyOf(node.key()), key -> new ArrayList<>())
                        .add(node.key());
            }

            for (var keys : byLane.values()) {
                keys.sort(java.util.Comparator.naturalOrder());
            }

            return new Graph(nodes, outgoing, byLane, topology);
        }

        /**
         * A candidate lane change: the origin waypoint and the
         * neighbor waypoint, on the lane next to it.
         */
        private record LaneChange(Node from, Waypoint neighbor) {

        }

        private static void addLaneChange(LaneChange change,
                                          java.util.Map<NodeKey, Node> nodes,
                                          java.util.Map<NodeKey, List<Edge>> outgoing) {
            var to = nodeOf(change.neighbor(), nodes);
            if (to == null || to.key().equals(change.from().key())) {
                return;
            }
            // a lane change is practically free: the cost is the
            // lateral distance between the two waypoints, plus a
            // small fixed price to prefer the current lane
            var cost = distance(change.from().location(), to.location()) * 0.1 + 0.05;
            outgoing.computeIfAbsent(change.from().key(), key -> new ArrayList<>())
                    .add(new Edge(to.key(), cost));
        }

        private static Node nodeOf(Waypoint waypoint, java.util.Map<NodeKey, Node> nodes) {
            if (waypoint == null) {
                return null;
            }
            var key = keyOf(waypoint);
            var existing = nodes.get(key);
            if (existing != null) {
                return existing;
            }
            var location = waypoint.getTransform().location();
            var node = new Node(key, waypoint, location);
            nodes.put(key, node);
            return node;
        }

        private static NodeKey keyOf(Waypoint waypoint) {
            return new NodeKey(
                    waypoint.getRoadId(),
                    waypoint.getSectionId(),
                    waypoint.getLaneId(),
                    Math.round(waypoint.getDistance() * 1_000_000d));
        }

        private static LaneKey laneKeyOf(NodeKey key) {
            return new LaneKey(key.roadId(), key.sectionId(), key.laneId());
        }

        Node node(NodeKey key) {
            return nodes.get(key);
        }

        /**
         * Finds the graph node closest to a waypoint that may not sit
         * exactly on a node (the projection onto the road may fall
         * between two waypoints of the topology).
         */
        Node closestTo(Waypoint waypoint) {
            var key = keyOf(waypoint);
            var exact = nodes.get(key);
            if (exact != null) {
                return exact;
            }
            var candidates = byLane.get(laneKeyOf(key));
            if (candidates == null || candidates.isEmpty()) {
                return null;
            }
            Node best = null;
            double bestDistance = Double.MAX_VALUE;
            for (var candidate : candidates) {
                var distance = Math.abs(nodes.get(candidate).key().distance() - key.distance());
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = nodes.get(candidate);
                }
            }
            return best;
        }

        List<NodeKey> successors(NodeKey key) {
            var edges = outgoing.get(key);
            if (edges == null) {
                return List.of();
            }
            var successors = new ArrayList<NodeKey>(edges.size());
            for (var edge : edges) {
                successors.add(edge.to());
            }
            return successors;
        }

        double cost(NodeKey from, NodeKey to) {
            var edges = outgoing.get(from);
            if (edges != null) {
                for (var edge : edges) {
                    if (edge.to().equals(to)) {
                        return edge.cost();
                    }
                }
            }
            var origin = nodes.get(from);
            var target = nodes.get(to);
            return (origin == null || target == null) ? Double.MAX_VALUE
                    : distance(origin.location(), target.location());
        }

        double straightLineDistance(NodeKey from, NodeKey to) {
            var origin = nodes.get(from);
            var target = nodes.get(to);
            if (origin == null || target == null) {
                return 0d;
            }
            return distance(origin.location(), target.location());
        }

        @Override
        public void close() {
            topology.close();
        }
    }

    // ---- geometry --------------------------------------------------

    /**
     * Classifies the turn inside a junction by comparing the origin
     * heading with the destination heading.
     */
    private RoadOption classifyTurn(Waypoint from, Waypoint to) {
        Double yawFrom = yawOf(from);
        Double yawTo = yawOf(to);
        if (yawFrom == null || yawTo == null) {
            // No orientation available: there is no way to tell left
            // from right, but the maneuver exists.
            return RoadOption.STRAIGHT;
        }
        double delta = normalizeDegrees(yawTo - yawFrom);
        if (Math.abs(delta) < TURN_THRESHOLD_DEGREES) {
            return RoadOption.STRAIGHT;
        }
        return delta > 0.0 ? RoadOption.RIGHT : RoadOption.LEFT;
    }

    /**
     * Lateral offset of {@code to} relative to {@code from}, in
     * meters. Positive means "to the right" of {@code from}.
     *
     * @return the offset, or {@code null} if the geometry is not
     *         available
     */
    private Double lateralOffset(Waypoint from, Waypoint to) {
        Location a = locationOf(from);
        Location b = locationOf(to);
        Double yaw = yawOf(from);
        if (null == a || null == b || null == yaw) {
            return null;
        }
        double radians = Math.toRadians(yaw);
        // "to the right" vector of the heading: a +90 degree turn
        // relative to the front of the vehicle (x forward, y to the
        // right).
        double rightX = -Math.sin(radians);
        double rightY = Math.cos(radians);
        return (b.x() - a.x()) * rightX + (b.y() - a.y()) * rightY;
    }

    private static double distance(Location a, Location b) {
        if (a == null || b == null) {
            return 0d;
        }
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double dz = b.z() - a.z();
        return Math.sqrt((dx * dx) + (dy * dy) + (dz * dz));
    }

    private static Location locationOf(Waypoint waypoint) {
        var transform = waypoint.getTransform();
        return transform == null ? null : transform.location();
    }

    private static Double yawOf(Waypoint waypoint) {
        var transform = waypoint.getTransform();
        if (transform == null || transform.rotation() == null) {
            return null;
        }
        return transform.rotation().yaw();
    }

    /**
     * Normalizes an angle to the {@code [-180, 180)} range.
     */
    private static double normalizeDegrees(double degrees) {
        double normalized = degrees % 360.0;
        if (normalized >= 180.0) {
            normalized -= 360.0;
        }
        if (normalized < -180.0) {
            normalized += 360.0;
        }
        return normalized;
    }

    // ---- graph expansion (used by maneuver classification) ---------

    /**
     * Returns the successor waypoints of {@code from}: ahead (the
     * farthest one within the sampling resolution), to the left and
     * to the right. No element is null.
     */
    private List<Waypoint> successorWaypoints(Waypoint from) {
        List<Waypoint> successors = new ArrayList<>(3);
        Waypoint forward = forwardWaypoint(from);
        if (forward != null) {
            successors.add(forward);
        }
        Waypoint left = from.getLeft();
        if (left != null) {
            successors.add(left);
        }
        Waypoint right = from.getRight();
        if (right != null) {
            successors.add(right);
        }
        return successors;
    }

    /**
     * Waypoint ahead of {@code from}, within the sampling
     * resolution.
     *
     * <p>{@link Waypoint#next(double)} may return {@code null} or an
     * empty list when the lane ends before the resolution (or when
     * the waypoint is already at the end of a road) -- both cases
     * are treated as "no successor ahead".</p>
     */
    private Waypoint forwardWaypoint(Waypoint from) {
        var next = from.next(samplingResolution);
        if (next == null) {
            return null;
        }
        try (next) {
            int size = next.size();
            if (size == 0) {
                return null;
            }
            // The last element is the farthest reachable point
            // within the resolution.
            return next.get(size - 1);
        }
    }
}
