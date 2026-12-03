package org.carla.javacpp.examples.java;

import org.carla.javacpp.api.Blueprint;
import org.carla.javacpp.api.Camera;
import org.carla.javacpp.api.Client;
import org.carla.javacpp.api.Location;
import org.carla.javacpp.api.MapTopology;
import org.carla.javacpp.api.Rotation;
import org.carla.javacpp.api.Transform;
import org.carla.javacpp.api.Vehicle;
import org.carla.javacpp.api.VehicleControl;
import org.carla.javacpp.api.Waypoint;
import org.carla.javacpp.api.WaypointList;
import org.carla.javacpp.api.World;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Drives a vehicle inside a live CARLA server and records, for every frame,
 * the lateral offset of the waypoint ahead relative to the heading of the
 * current waypoint. The frames are written as PNGs so they can be assembled
 * into an animated GIF.
 *
 * <p>The camera is re-created on every frame with a relative yaw of
 * {@code -vehicleYaw}, which keeps the view locked to the world (north up)
 * while the blue heading arrow rotates with the vehicle.</p>
 *
 * <p>The lateral offset itself is the same computation as
 * {@code GlobalRoutePlanner.lateralOffset}: the projection of {@code (b - a)}
 * on the right vector of the heading, {@code (-sin yaw, cos yaw)}.</p>
 *
 * <p>In {@code right} mode the route is built explicitly: the straight
 * approach, the right branch of the junction (discovered from the junction
 * lanes of the map) and the road after the turn. The vehicle follows that
 * polyline with a pure pursuit controller, so the car really turns right
 * instead of guessing with the steering.</p>
 */
public final class CarlaLateralOffsetAnimation {

    private static final double CAMERA_HEIGHT = 25.0;
    private static final int WIDTH = 900;
    private static final int HEIGHT = 620;
    private static final double VERTICAL_FOV = 90.0;
    private static final double LOOKAHEAD = 7.0;

    private enum RoadOption {
        VOID, LEFT, RIGHT, STRAIGHT, LANEFOLLOW, CHANGELANELEFT, CHANGELANERIGHT
    }

    /** A point of the route: position, heading and the distance along the lane. */
    private record Node(double x, double y, double z, double yaw, double distance, boolean junction,
                        int roadId, int laneId) {
    }

    /** The planned route and the id of the junction lane it takes. */
    private static final class Plan {
        final List<Node> route;
        final int branchRoadId;

        Plan(List<Node> route, int branchRoadId) {
            this.route = route;
            this.branchRoadId = branchRoadId;
        }
    }

    private CarlaLateralOffsetAnimation() {
    }

    // ---- the lateral offset, same computation as GlobalRoutePlanner -------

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

    private static Double lateralOffset(Waypoint from, Waypoint to) {
        Location a = locationOf(from);
        Location b = locationOf(to);
        Double yaw = yawOf(from);
        if (a == null || b == null || yaw == null) {
            return null;
        }
        double radians = Math.toRadians(yaw);
        double rightX = -Math.sin(radians);
        double rightY = Math.cos(radians);
        return (b.x() - a.x()) * rightX + (b.y() - a.y()) * rightY;
    }

    private static double normalizeDegrees(double degrees) {
        double normalized = degrees % 360.0;
        if (normalized > 180.0) {
            normalized -= 360.0;
        } else if (normalized < -180.0) {
            normalized += 360.0;
        }
        return normalized;
    }

    private static RoadOption classifyManeuver(Waypoint from, Waypoint to) {
        return classifyManeuver(from.isJunction(), to.isJunction(), from.getLaneId(), to.getLaneId(),
            yawOf(from), yawOf(to), lateralOffset(from, to));
    }

    /**
     * The classification of the maneuver, from the two points the lateral
     * offset was computed with.
     */
    private static RoadOption classifyManeuver(boolean fromJunction, boolean toJunction,
                                               int fromLaneId, int toLaneId,
                                               Double fromYaw, Double toYaw,
                                               Double lateral) {
        if (fromJunction || toJunction) {
            if (fromYaw == null || toYaw == null) {
                return RoadOption.STRAIGHT;
            }
            double delta = normalizeDegrees(toYaw - fromYaw);
            if (Math.abs(delta) < 35.0) {
                return RoadOption.STRAIGHT;
            }
            return delta > 0.0 ? RoadOption.RIGHT : RoadOption.LEFT;
        }
        if (fromLaneId == toLaneId) {
            return RoadOption.LANEFOLLOW;
        }
        if (lateral == null) {
            boolean toTheRight = Math.abs(toLaneId) > Math.abs(fromLaneId);
            return toTheRight
                ? RoadOption.CHANGELANERIGHT
                : RoadOption.CHANGELANELEFT;
        }
        return lateral > 0.0 ? RoadOption.CHANGELANERIGHT : RoadOption.CHANGELANELEFT;
    }

    /** The lateral offset between two points of the route. */
    private static Double lateralOffset(Node from, Node to) {
        double radians = Math.toRadians(from.yaw());
        double rightX = -Math.sin(radians);
        double rightY = Math.cos(radians);
        return (to.x() - from.x()) * rightX + (to.y() - from.y()) * rightY;
    }

    /**
     * The projection of the position on the route: the index of the segment
     * and, in {@code factor}, the position inside that segment.
     */
    private static int projectOnRoute(List<Node> nodes, Location car, double[] factor) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        double bestFactor = 0.0;
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            double dx = b.x() - a.x();
            double dy = b.y() - a.y();
            double lengthSquared = dx * dx + dy * dy;
            double t = lengthSquared == 0.0 ? 0.0
                : ((car.x() - a.x()) * dx + (car.y() - a.y()) * dy) / lengthSquared;
            t = Math.max(0.0, Math.min(1.0, t));
            double px = a.x() + t * dx;
            double py = a.y() + t * dy;
            double distance = Math.hypot(car.x() - px, car.y() - py);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
                bestFactor = t;
            }
        }
        factor[0] = bestFactor;
        return best;
    }

    /** The point of the route at {@code factor} inside the segment. */
    private static Node interpolateOnRoute(List<Node> nodes, int index, double factor) {
        Node a = nodes.get(index);
        Node b = nodes.get(Math.min(index + 1, nodes.size() - 1));
        return new Node(a.x() + factor * (b.x() - a.x()), a.y() + factor * (b.y() - a.y()),
            a.z(), a.yaw() + factor * normalizeDegrees(b.yaw() - a.yaw()), 0.0,
            a.junction(), a.roadId(), a.laneId());
    }

    /**
     * The node about {@code distance} meters ahead of the point that sits at
     * {@code factor} inside the segment that starts at {@code index}.
     */
    private static Node advanceAlong(List<Node> nodes, int index, double factor, double distance) {
        double remaining = distance;
        for (int i = index; i + 1 < nodes.size(); i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            double segment = Math.hypot(b.x() - a.x(), b.y() - a.y());
            double from = i == index ? factor * segment : 0.0;
            double available = segment - from;
            if (available >= remaining) {
                double f = segment == 0.0 ? 0.0 : (from + remaining) / segment;
                return new Node(a.x() + f * (b.x() - a.x()), a.y() + f * (b.y() - a.y()),
                    a.z(), b.yaw(), 0.0, b.junction(), b.roadId(), b.laneId());
            }
            remaining -= available;
        }
        return nodes.get(nodes.size() - 1);
    }

    // ---- the map: junction lanes -----------------------------------------

    private static Node nodeOf(Waypoint waypoint) {
        Transform transform = waypoint.getTransform();
        Location location = transform.location();
        Rotation rotation = transform.rotation();
        return new Node(location.x(), location.y(), location.z(), rotation.yaw(),
            waypoint.getDistance(), waypoint.isJunction(), waypoint.getRoadId(),
            waypoint.getLaneId());
    }

    /**
     * Reads a waypoint ahead of {@code from} and copies its data, so the
     * native object can be released right away.
     */
    private static Node nextNode(Waypoint from, double distance) {
        try (WaypointList next = from.next(distance)) {
            if (next.isEmpty()) {
                return null;
            }
            return nodeOf(next.get(0));
        }
    }

    /**
     * Every lane of every junction of the map, grouped by road and lane id.
     * A junction lane is a curve that connects an incoming road to an
     * outgoing one, so the exit heading of the lane tells which turn it
     * performs.
     */
    private static final class JunctionIndex {
        private final java.util.Map<String, List<Node>> lanes = new java.util.HashMap<>();

        JunctionIndex(MapTopology map) {
            try (WaypointList all = map.generateWaypoints(2.0)) {
                for (Waypoint waypoint : all) {
                    if (!waypoint.isJunction()) {
                        continue;
                    }
                    String key = waypoint.getRoadId() + "/" + waypoint.getLaneId();
                    lanes.computeIfAbsent(key, k -> new ArrayList<>()).add(nodeOf(waypoint));
                }
            }
            for (List<Node> lane : lanes.values()) {
                lane.sort((a, b) -> Double.compare(a.distance(), b.distance()));
            }
        }

        int size() {
            return lanes.size();
        }
    }

    /**
     * Builds the polyline the vehicle must follow: the straight approach, the
     * right branch of the junction ahead and the road after the turn.
     */
    private static Plan buildRightTurnRoute(MapTopology map, JunctionIndex index, Location start,
                                            boolean rightTurn) {
        List<Node> route = new ArrayList<>();
        int branchRoadId = -1;
        Waypoint from = map.getWaypoint(start);
        if (from == null) {
            return new Plan(route, branchRoadId);
        }
        double approachYaw = yawOf(from);

        // 1. the approach, until the first junction waypoint.
        Node junctionEntry = null;
        for (double d = 2.0; d <= 60.0; d += 2.0) {
            Node node = nextNode(from, d);
            if (node == null) {
                break;
            }
            if (node.junction()) {
                junctionEntry = node;
                break;
            }
            route.add(node);
        }
        if (junctionEntry == null) {
            return new Plan(route, branchRoadId);
        }

        // 2. the branch of the junction: the lane that enters with the heading
        //    of the approach and leaves about 90 degrees to the chosen side.
        List<Node> branch = null;
        double bestScore = Double.MAX_VALUE;
        int bestRoadId = Integer.MAX_VALUE;
        for (List<Node> lane : index.lanes.values()) {
            Node entry = lane.get(0);
            if (Math.hypot(entry.x() - junctionEntry.x(), entry.y() - junctionEntry.y()) > 40.0) {
                continue;
            }
            if (Math.abs(normalizeDegrees(entry.yaw() - approachYaw)) > 50.0) {
                continue;
            }
            Node exit = lane.get(lane.size() - 1);
            double turn = normalizeDegrees(exit.yaw() - approachYaw);
            double score;
            if (rightTurn) {
                if (turn < 35.0 || turn > 145.0) {
                    continue;
                }
                score = Math.abs(turn - 90.0);
            } else {
                if (turn < -145.0 || turn > -35.0) {
                    continue;
                }
                score = Math.abs(turn + 90.0);
            }
            // The road id breaks the tie between the two left branches of the
            // same junction, so the route is always the same one.
            int roadId = entry.roadId();
            if (score < bestScore || (score == bestScore && roadId < bestRoadId)) {
                bestScore = score;
                bestRoadId = roadId;
                branch = lane;
            }
        }
        if (branch == null) {
            return new Plan(route, branchRoadId);
        }
        route.addAll(branch);
        branchRoadId = branch.get(0).roadId();

        // 3. the road after the turn.
        Node last = branch.get(branch.size() - 1);
        Waypoint exitWaypoint = map.getWaypoint(new Location(last.x(), last.y(), last.z()));
        if (exitWaypoint != null) {
            for (double d = 2.0; d <= 160.0; d += 2.0) {
                Node node = nextNode(exitWaypoint, d);
                if (node == null) {
                    break;
                }
                route.add(node);
            }
        }
        return new Plan(route, branchRoadId);
    }

    // ---- the pure pursuit controller -------------------------------------

    private static final class RouteFollower {
        private final List<Node> route;

        RouteFollower(List<Node> route) {
            this.route = route;
        }

        void apply(Vehicle vehicle, Location car, double yaw) {
            if (route.size() < 2) {
                return;
            }
            Node target = lookahead(car, LOOKAHEAD);
            double dx = target.x() - car.x();
            double dy = target.y() - car.y();
            double cos = Math.cos(Math.toRadians(yaw));
            double sin = Math.sin(Math.toRadians(yaw));
            double forward = dx * cos + dy * sin;
            double right = -dx * sin + dy * cos;
            double angle = Math.atan2(right, forward);

            float steer = (float) Math.max(-0.7, Math.min(0.7, angle * 1.1));
            float throttle = (float) Math.max(0.15, 0.5 - 0.35 * Math.min(1.0, Math.abs(angle) / 0.9));
            vehicle.applyControl(new VehicleControl().throttle(throttle).steer(steer));
        }

        /**
         * The point of the route that is {@code lookahead} meters ahead of the
         * projection of the vehicle on the polyline.
         */
        private Node lookahead(Location car, double lookahead) {
            int bestIndex = 0;
            double bestT = 0.0;
            double bestDistance = Double.MAX_VALUE;
            for (int i = 0; i + 1 < route.size(); i++) {
                Node a = route.get(i);
                Node b = route.get(i + 1);
                double dx = b.x() - a.x();
                double dy = b.y() - a.y();
                double lengthSquared = dx * dx + dy * dy;
                double t = lengthSquared == 0.0 ? 0.0
                    : ((car.x() - a.x()) * dx + (car.y() - a.y()) * dy) / lengthSquared;
                t = Math.max(0.0, Math.min(1.0, t));
                double px = a.x() + t * dx;
                double py = a.y() + t * dy;
                double distance = Math.hypot(car.x() - px, car.y() - py);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    bestIndex = i;
                    bestT = t;
                }
            }

            double remaining = lookahead;
            for (int i = bestIndex; i + 1 < route.size(); i++) {
                Node a = route.get(i);
                Node b = route.get(i + 1);
                double segment = Math.hypot(b.x() - a.x(), b.y() - a.y());
                if (segment < 1e-6) {
                    continue;
                }
                double from = i == bestIndex ? bestT * segment : 0.0;
                double available = segment - from;
                if (available >= remaining) {
                    double t = (from + remaining) / segment;
                    return new Node(a.x() + t * (b.x() - a.x()), a.y() + t * (b.y() - a.y()),
                        a.z(), b.yaw(), 0.0, false, 0, 0);
                }
                remaining -= available;
            }
            return route.get(route.size() - 1);
        }
    }

    // ---- main --------------------------------------------------------------

    public static void main(String[] args) throws Exception {
        File outDir = new File(args.length > 0 ? args[0] : ".");
        int frameCount = args.length > 1 ? Integer.parseInt(args[1]) : 120;
        String mode = args.length > 2 ? args[2] : "right";
        boolean leftTurn = "left".equals(mode) || "planleft".equals(mode);
        boolean planOnly = mode.startsWith("plan");
        boolean rightMode = planOnly || leftTurn || "right".equals(mode);
        boolean circle = !(args.length > 3 && "nocircle".equals(args[3]));
        outDir.mkdirs();

        try (var client = new Client("localhost", 2000)) {
            client.setTimeout(Duration.ofSeconds(120));

            try (var world = client.getWorld();
                 var map = world.getMap();
                 var blueprints = world.getBlueprintLibrary()) {

                System.out.println("CARLA map: " + world.getMapName());
                System.out.println("modo: " + mode);

                var vehicleBlueprint = blueprints.filter("vehicle.*").get(0)
                    .setAttribute("role_name", "lateral-offset-gif");

                // Clean the world from the previous take: the actors of
                // the snapshot belong to the simulation and not to the
                // caller, so closing their handle would not remove
                // them. The destruction is explicit.
                try (var actors = world.getActors()) {
                    for (var actor : actors) {
                        String typeId = actor.getTypeId();
                        if (typeId != null && typeId.startsWith("vehicle.")) {
                            actor.destroy();
                        }
                        actor.close();
                    }
                }

                Vehicle chosen = null;
                Transform spawn = null;
                Plan plan = null;

                if (rightMode) {
                    JunctionIndex index = new JunctionIndex(map);
                    System.out.println("junction lanes found: " + index.size());

                    // The right turn leaves from the right lane of the
                    // eastbound road (y = 28.0) and the left turn from the
                    // left one (y = 24.5).
                    double laneY = leftTurn ? 24.5 : 28.0;
                    int laneId = leftTurn ? -1 : -2;

                    for (double x : new double[] {-85.0, -83.0, -81.0, -87.0, -79.0, -77.0}) {
                        Waypoint waypoint = map.getWaypoint(new Location(x, laneY, 0.0));
                        if (waypoint == null || waypoint.isJunction()) {
                            continue;
                        }
                        if (waypoint.getLaneId() != laneId) {
                            continue;
                        }
                        Node node = nodeOf(waypoint);
                        if (Math.abs(normalizeDegrees(node.yaw())) > 5.0) {
                            continue;
                        }
                        Transform candidate = waypoint.getTransform();
                        Vehicle spawned = world.trySpawnVehicle(vehicleBlueprint, candidate);
                        if (spawned != null) {
                            chosen = spawned;
                            spawn = candidate;
                            break;
                        }
                    }
                    if (chosen == null) {
                        throw new IllegalStateException("could not spawn the vehicle");
                    }
                    plan = buildRightTurnRoute(map, index, spawn.location(), !leftTurn);
                    List<Node> route = plan.route;
                    System.out.println("route points: " + route.size()
                        + " (branch road " + plan.branchRoadId + ")");
                    for (int i = 0; i < route.size(); i++) {
                        Node node = route.get(i);
                        System.out.println(String.format(Locale.ROOT,
                            "  %3d (%9.2f,%9.2f) yaw=%8.2f junction=%s",
                            i, node.x(), node.y(), node.yaw(), node.junction()));
                    }
                    if (planOnly) {
                        chosen.destroy();
                        return;
                    }
                } else {
                    for (var spawnPoint : world.getSpawnPoints()) {
                        var spawned = world.trySpawnVehicle(vehicleBlueprint, spawnPoint);
                        if (spawned != null) {
                            chosen = spawned;
                            spawn = spawnPoint;
                            break;
                        }
                    }
                    if (chosen == null) {
                        throw new IllegalStateException("could not spawn the vehicle");
                    }
                }

                List<String> log = new ArrayList<>();
                final Vehicle vehicle = chosen;
                try (vehicle) {
                    RouteFollower follower = rightMode
                        ? new RouteFollower(plan.route)
                        : null;

                    Camera camera = null;
                    boolean inJunction = false;
                    boolean sawTurn = false;
                    double yawAtJunction = 0.0;
                    int settleFrames = 0;

                    for (int frame = 0; frame < frameCount; frame++) {
                        var transform = vehicle.getTransform();
                        double yaw = transform.rotation().yaw();
                        Location car = transform.location();

                        if (follower != null) {
                            follower.apply(vehicle, car, yaw);
                        } else {
                            Thread.sleep(60);
                        }

                        // Let the physics settle before reading the state.
                        Thread.sleep(30);

                        transform = vehicle.getTransform();
                        yaw = transform.rotation().yaw();
                        car = transform.location();

                        Waypoint from = map.getWaypoint(car);
                        if (from == null) {
                            Thread.sleep(100);
                            continue;
                        }

                        Double lateral;
                        RoadOption option;
                        Node fromNode;
                        Node aheadNode;
                        boolean turning = from.isJunction();
                        if (turning && plan != null && plan.branchRoadId > 0) {
                            // Inside a junction several lanes overlap and the
                            // closest one flickers between frames, so the
                            // lateral offset is measured on the lane of the
                            // route, exactly like the GlobalRoutePlanner does
                            // with its own waypoints.
                            double[] factor = new double[1];
                            int index = projectOnRoute(plan.route, car, factor);
                            fromNode = interpolateOnRoute(plan.route, index, factor[0]);
                            aheadNode = advanceAlong(plan.route, index, factor[0], 20.0);
                            lateral = lateralOffset(fromNode, aheadNode);
                            option = classifyManeuver(fromNode.junction(), aheadNode.junction(),
                                fromNode.laneId(), aheadNode.laneId(),
                                fromNode.yaw(), aheadNode.yaw(), lateral);
                        } else {
                            Waypoint ahead = null;
                            for (double d : new double[] {20.0, 15.0, 10.0, 5.0, 2.0}) {
                                try (WaypointList next = from.next(d)) {
                                    if (!next.isEmpty()) {
                                        ahead = next.get(0);
                                        break;
                                    }
                                }
                            }
                            if (ahead == null) {
                                continue;
                            }
                            fromNode = nodeOf(from);
                            aheadNode = nodeOf(ahead);
                            lateral = lateralOffset(from, ahead);
                            option = classifyManeuver(from, ahead);
                        }

                        if (turning && !inJunction) {
                            inJunction = true;
                            yawAtJunction = yaw;
                        }
                        if (option == RoadOption.RIGHT || option == RoadOption.LEFT) {
                            sawTurn = true;
                        }

                        // World-locked camera: relative yaw cancels the yaw
                        // of the vehicle, so the map does not rotate.
                        if (camera != null) {
                            camera.destroy();
                        }
                        camera = world.spawnRgbCamera(vehicle,
                            new Transform(new Location(0.0, 0.0, CAMERA_HEIGHT),
                                new Rotation(-90.0, -yaw, 0.0)),
                            WIDTH, HEIGHT, VERTICAL_FOV);

                        var image = camera.pollImage(3000);
                        if (image == null) {
                            continue;
                        }
                        BufferedImage frameImage = image.toBufferedImage();
                        draw(frameImage, car, yaw, fromNode, aheadNode, lateral, option, frame,
                            turning, mode, circle);

                        File file = new File(outDir, String.format(Locale.ROOT, "frame_%03d.png", frame));
                        ImageIO.write(frameImage, "png", file);

                        String line = String.format(Locale.ROOT,
                            "frame=%03d x=%.1f y=%.1f yaw=%.2f lane=%d lateral=%s maneuver=%s",
                            frame, car.x(), car.y(), yaw, from.getLaneId(),
                            lateral == null ? "null" : String.format(Locale.ROOT, "%+.3f", lateral),
                            option);
                        log.add(line);
                        if (frame % 10 == 0) {
                            System.out.println(line);
                        }

                        // Stop once the turn is done: the tail of the GIF only
                        // needs to show the vehicle settling on the new road.
                        if (inJunction && !from.isJunction() && sawTurn
                            && Math.abs(normalizeDegrees(yaw - yawAtJunction)) > 55.0) {
                            settleFrames++;
                            if (settleFrames >= 14) {
                                System.out.println("turn finished at frame " + frame);
                                break;
                            }
                        }
                    }
                    if (camera != null) {
                        camera.destroy();
                    }
                }

                File logFile = new File(outDir, "frames.log");
                java.nio.file.Files.write(logFile.toPath(), log);
                System.out.println("wrote " + logFile.getAbsolutePath());
            }
        }
    }

    // ---- drawing -----------------------------------------------------------

    private static void draw(BufferedImage frame, Location car, double yaw, Node from,
                             Node ahead, Double lateral, RoadOption option, int frameIndex,
                             boolean turning, String mode, boolean circle) {
        Graphics2D g = frame.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        double metersPerPixel = 2.0 * CAMERA_HEIGHT * Math.tan(Math.toRadians(VERTICAL_FOV / 2.0)) / HEIGHT;
        double cx = WIDTH / 2.0;
        double cy = HEIGHT / 2.0;

        // The camera is world-locked (absolute yaw 0): world +x is up in the
        // image and world +y is to the right.
        java.util.function.ToDoubleFunction<Location> toPixelX = p -> cx + (p.y() - car.y()) / metersPerPixel;
        java.util.function.ToDoubleFunction<Location> toPixelY = p -> cy - (p.x() - car.x()) / metersPerPixel;

        double cos = Math.cos(Math.toRadians(yaw));
        double sin = Math.sin(Math.toRadians(yaw));

        Location a = new Location(from.x(), from.y(), from.z());
        Location b = new Location(ahead.x(), ahead.y(), ahead.z());

        // Right axis of the current waypoint heading.
        double rightX = -sin;
        double rightY = cos;
        Location axisEnd = new Location(a.x() + rightX * 9.0, a.y() + rightY * 9.0, a.z());
        Location axisStart = new Location(a.x() - rightX * 4.0, a.y() - rightY * 4.0, a.z());

        g.setColor(new Color(210, 30, 40, 200));
        g.setStroke(new BasicStroke(2.5f));
        g.draw(new Line2D.Double(toPixelX.applyAsDouble(axisStart), toPixelY.applyAsDouble(axisStart),
            toPixelX.applyAsDouble(axisEnd), toPixelY.applyAsDouble(axisEnd)));

        // Lateral segment: from the projection of b on the right axis to b.
        if (lateral != null) {
            Location projection = new Location(
                a.x() + rightX * lateral, a.y() + rightY * lateral, a.z());
            double px = toPixelX.applyAsDouble(projection);
            double py = toPixelY.applyAsDouble(projection);
            double bx = toPixelX.applyAsDouble(b);
            double by = toPixelY.applyAsDouble(b);
            g.setColor(new Color(255, 255, 255, 220));
            g.setStroke(new BasicStroke(9f));
            g.draw(new Line2D.Double(px, py, bx, by));
            g.setColor(new Color(210, 30, 40));
            g.setStroke(new BasicStroke(5f));
            g.draw(new Line2D.Double(px, py, bx, by));

            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(4f));
            int s = 10;
            g.draw(new Line2D.Double(px - s, py, px - s, py - s));
            g.draw(new Line2D.Double(px - s, py - s, px, py - s));
            g.setColor(new Color(210, 30, 40));
            g.setStroke(new BasicStroke(2.5f));
            g.draw(new Line2D.Double(px - s, py, px - s, py - s));
            g.draw(new Line2D.Double(px - s, py - s, px, py - s));
        }

        // Target marker.
        double bx = toPixelX.applyAsDouble(b);
        double by = toPixelY.applyAsDouble(b);
        g.setColor(new Color(20, 20, 20));
        g.fillRect((int) bx - 8, (int) by - 8, 16, 16);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f));
        g.drawRect((int) bx - 8, (int) by - 8, 16, 16);

        // Heading of the vehicle (blue) and its right vector (red).
        double hx = cx + sin * 6.0 / metersPerPixel;
        double hy = cy - cos * 6.0 / metersPerPixel;
        drawArrow(g, cx, cy, hx, hy, new Color(30, 90, 220), 5f);
        double rx = cx + cos * 4.0 / metersPerPixel;
        double ry = cy + sin * 4.0 / metersPerPixel;
        drawArrow(g, cx, cy, rx, ry, new Color(210, 30, 40), 5f);

        // ---- HUD ----
        int panelH = 184;
        int panelY = HEIGHT - panelH - 14;
        g.setColor(new Color(0, 0, 0, 175));
        g.fillRect(14, panelY, 620, panelH);
        g.setColor(new Color(255, 255, 255, 55));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(14, panelY, 620, panelH);

        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.setColor(new Color(30, 90, 220));
        g.drawString("yaw (heading) = " + String.format(Locale.ROOT, "%.2f", yaw) + " deg", 30, panelY + 32);
        g.setColor(new Color(255, 120, 120));
        g.drawString("right = (-sin yaw, cos yaw) = ("
            + String.format(Locale.ROOT, "%.2f", rightX) + ", "
            + String.format(Locale.ROOT, "%.2f", rightY) + ")", 30, panelY + 62);

        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 21));
        g.setColor(Color.WHITE);
        g.drawString("lateral (20 m ahead) = "
            + (lateral == null ? "null" : String.format(Locale.ROOT, "%+.3f", lateral) + " m"), 30, panelY + 96);
        g.setColor(new Color(120, 235, 170));
        g.drawString("maneuver = " + option, 30, panelY + 128);

        if (turning) {
            g.setColor(new Color(255, 200, 90));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 23));
            g.drawString("right".equals(mode) ? ">> TURNING RIGHT <<" : ">> TURNING LEFT <<",
                30, panelY + 162);
        }

        // Compass, top right.
        int ccx = WIDTH - 78;
        int ccy = 88;
        int radius = 46;
        g.setColor(new Color(0, 0, 0, 175));
        g.fillOval(ccx - radius - 8, ccy - radius - 8, 2 * radius + 16, 2 * radius + 16);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f));
        g.drawOval(ccx - radius, ccy - radius, 2 * radius, 2 * radius);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        g.drawString("N", ccx - 6, ccy - radius + 2);
        double needle = Math.toRadians(yaw);
        g.setColor(new Color(30, 90, 220));
        g.setStroke(new BasicStroke(4f));
        g.draw(new Line2D.Double(ccx, ccy,
            ccx + Math.sin(needle) * (radius - 10), ccy - Math.cos(needle) * (radius - 10)));

        // Trigonometry circle: the heading on the unit circle, the right
        // vector 90 degrees ahead and the sin/cos projections.
        if (circle) {
            drawTrigonometryCircle(g, yaw);
        }

        // Title.
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, WIDTH, 46);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
        g.drawString("lateralOffset - CARLA Town10HD_Opt - " + mode.toUpperCase(), 14, 32);

        g.dispose();
    }

    /**
     * Draws the trigonometry circle: the heading as a ray of the unit circle,
     * the right vector 90 degrees ahead of it and the sin/cos projections of
     * the heading on the world axes.
     *
     * <p>The circle is world-locked, exactly like the top-down camera and the
     * compass: up is the world +x axis and right is the world +y axis, so the
     * blue ray turns clockwise when the vehicle turns right and the red ray
     * always stays 90 degrees ahead of it.</p>
     */
    private static void drawTrigonometryCircle(Graphics2D g, double yaw) {
        final int panelX = 646;
        final int panelY = 226;
        final int panelW = 246;
        final int panelH = 354;
        final double ccx = panelX + panelW / 2.0;
        final double ccy = panelY + 112;
        final double radius = 90;

        double cos = Math.cos(Math.toRadians(yaw));
        double sin = Math.sin(Math.toRadians(yaw));

        // Plate.
        g.setColor(new Color(0, 0, 0, 208));
        g.fillRect(panelX, panelY, panelW, panelH);
        g.setColor(new Color(255, 255, 255, 55));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(panelX, panelY, panelW, panelH);

        // Unit circle and the world axes.
        g.setColor(new Color(255, 255, 255, 210));
        g.setStroke(new BasicStroke(2.5f));
        g.drawOval((int) (ccx - radius), (int) (ccy - radius),
            (int) (2 * radius), (int) (2 * radius));

        g.setColor(new Color(255, 255, 255, 80));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Line2D.Double(ccx, ccy - radius, ccx, ccy + radius));
        g.draw(new Line2D.Double(ccx - radius, ccy, ccx + radius, ccy));

        // The rays: the heading (blue) and the right vector (red).
        double hx = ccx + sin * radius;
        double hy = ccy - cos * radius;
        double rx = ccx + cos * radius;
        double ry = ccy + sin * radius;

        // Projections of the heading: sin on the +y axis, cos on the +x axis.
        g.setColor(new Color(255, 255, 255, 150));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
            new float[] {6f, 6f}, 0f));
        g.draw(new Line2D.Double(hx, hy, ccx, hy));
        g.draw(new Line2D.Double(hx, hy, hx, ccy));

        // The angle between the +x axis and the heading.
        double arcRadius = 42;
        double step = yaw >= 0.0 ? 2.0 : -2.0;
        g.setColor(new Color(120, 235, 170, 230));
        g.setStroke(new BasicStroke(3f));
        var arc = new java.awt.geom.Path2D.Double();
        for (double t = 0.0; yaw >= 0.0 ? t <= yaw : t >= yaw; t += step) {
            double px = ccx + arcRadius * Math.sin(Math.toRadians(t));
            double py = ccy - arcRadius * Math.cos(Math.toRadians(t));
            if (t == 0.0) {
                arc.moveTo(px, py);
            } else {
                arc.lineTo(px, py);
            }
        }
        g.draw(arc);

        drawArrow(g, ccx, ccy, hx, hy, new Color(30, 90, 220), 5f);
        drawArrow(g, ccx, ccy, rx, ry, new Color(210, 30, 40), 5f);

        // Axis labels.
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
        g.setColor(new Color(255, 255, 255, 180));
        g.drawString("+x", (int) (ccx - 11), (int) (ccy - radius - 8));
        g.drawString("+y", (int) (ccx + radius - 20), (int) (ccy + 24));

        // Legend, inside the panel.
        int textX = panelX + 14;
        int textY = panelY + 232;
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 17));
        g.setColor(new Color(120, 235, 170));
        g.drawString("yaw = " + String.format(Locale.ROOT, "%.1f", yaw) + " deg", textX, textY);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        g.setColor(Color.WHITE);
        g.drawString("cos(yaw) = " + String.format(Locale.ROOT, "%+.3f", cos), textX, textY + 23);
        g.drawString("sin(yaw) = " + String.format(Locale.ROOT, "%+.3f", sin), textX, textY + 46);
        g.setColor(new Color(30, 90, 220));
        g.drawString("heading = (cos yaw, sin yaw)", textX, textY + 69);
        g.setColor(new Color(255, 120, 120));
        g.drawString("right = (-sin yaw, cos yaw)", textX, textY + 92);
        g.setColor(new Color(255, 255, 255, 210));
        g.drawString("lateral = (b - a) . right", textX, textY + 115);
    }

    private static void drawArrow(Graphics2D g, double x1, double y1, double x2, double y2,
                                  Color color, float width) {
        g.setColor(new Color(255, 255, 255, 225));
        g.setStroke(new BasicStroke(width + 5f));
        g.draw(new Line2D.Double(x1, y1, x2, y2));

        g.setColor(color);
        g.setStroke(new BasicStroke(width));
        g.draw(new Line2D.Double(x1, y1, x2, y2));
        double angle = Math.atan2(y2 - y1, x2 - x1);
        double size = 20;
        int[] xs = {(int) x2,
            (int) (x2 - size * Math.cos(angle - Math.PI / 6)),
            (int) (x2 - size * Math.cos(angle + Math.PI / 6))};
        int[] ys = {(int) y2, (int) (y2 - size * Math.sin(angle - Math.PI / 6)),
            (int) (y2 - size * Math.sin(angle + Math.PI / 6))};
        g.setColor(new Color(255, 255, 255, 225));
        g.fillPolygon(new int[] {xs[0], xs[1], xs[2], (int) x2},
            new int[] {ys[0], ys[1], ys[2], (int) y2}, 4);
        g.setColor(color);
        g.fillPolygon(xs, ys, 3);
    }
}
