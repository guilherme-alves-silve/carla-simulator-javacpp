package org.carla.javacpp.examples.java;

import org.carla.javacpp.agents.navigation.GlobalRoutePlanner;
import org.carla.javacpp.agents.navigation.GlobalRoutePlanner.RoadOption;
import org.carla.javacpp.agents.navigation.GlobalRoutePlanner.RouteEntry;
import org.carla.javacpp.api.Blueprint;
import org.carla.javacpp.api.BlueprintLibrary;
import org.carla.javacpp.api.Camera;
import org.carla.javacpp.api.CameraImage;
import org.carla.javacpp.api.Client;
import org.carla.javacpp.api.Location;
import org.carla.javacpp.api.MapTopology;
import org.carla.javacpp.api.Rotation;
import org.carla.javacpp.api.Topology;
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
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Records an animation of the route planning API of the 0.3.0 binding.
 *
 * <p>The animation is a schematic top-down view of the road network of the
 * map, built from the data the binding returns:</p>
 *
 * <ul>
 *   <li>{@code MapTopology.getTopology()} returns the whole road network as
 *       consecutive waypoint pairs -- it is drawn as the graph the planner
 *       searches on;</li>
 *   <li>{@code GlobalRoutePlanner.traceRoute(origin, destination)} returns
 *       the planned route, one entry per road section, with the maneuver of
 *       every step -- the route is then sampled along the lanes, exactly as
 *       an agent driving it would follow it;</li>
 *   <li>a real vehicle, spawned in the live simulator, drives the planned
 *       route with a pure pursuit controller -- its position is the moving
 *       marker, and the panel on the right reports the live values of the
 *       API.</li>
 * </ul>
 *
 * <p>The frames are written as PNG files so they can be assembled into an
 * animated GIF (the format GitHub renders inline) with ffmpeg.</p>
 */
public final class CarlaRoutePlanningAnimation {

    // ---- canvas ---------------------------------------------------------

    private static final int CANVAS_WIDTH = 720;
    private static final int CANVAS_HEIGHT = 500;
    private static final int MAP_WIDTH = 500;
    private static final int MAP_HEIGHT = CANVAS_HEIGHT;
    private static final int HUD_WIDTH = CANVAS_WIDTH - MAP_WIDTH;

    private static final Color MAP_BACKGROUND = new Color(0x0d1117);
    private static final Color LANE_COLOR = new Color(0x24313f);
    private static final Color TOPOLOGY_COLOR = new Color(0x3d6a86);
    private static final Color ROUTE_LANE = new Color(0x2ea043);
    private static final Color ROUTE_LEFT = new Color(0xf0883e);
    private static final Color ROUTE_RIGHT = new Color(0x58a6ff);
    private static final Color ROUTE_LANE_CHANGE = new Color(0xa371f7);
    private static final Color TRAVELED_COLOR = new Color(0x56d364);
    private static final Color JUNCTION_COLOR = new Color(0xd29922);
    private static final Color START_COLOR = new Color(0x3fb950);
    private static final Color GOAL_COLOR = new Color(0xf85149);
    private static final Color CAR_COLOR = new Color(0xff7b39);
    private static final Color HUD_BACKGROUND = new Color(0x010409);
    private static final Color HUD_TEXT = new Color(0xc9d1d9);
    private static final Color HUD_DIM = new Color(0x8b949e);
    private static final Color HUD_ACCENT = new Color(0x58a6ff);
    private static final Color HUD_RULE = new Color(0x30363d);

    private static final double SAMPLE_STEP = 2.0;
    private static final double LOOKAHEAD = 7.0;
    private static final double TARGET_ROUTE_LENGTH = 180.0;
    private static final double PROJECTION_TOLERANCE = 0.1;

    private CarlaRoutePlanningAnimation() {
    }

    // ---- the sampled route ----------------------------------------------

    /** One point of the route, with the maneuver that leads to it. */
    private record Point(double x, double y, double yaw, boolean junction,
                         int laneId, RoadOption option, int roadId, int sectionId) {
    }

    /** The planned route as a polyline, with the maneuver of every step. */
    private static final class Route {
        final List<Point> points = new ArrayList<>();
        final double[] cumulative;
        final double length;

        Route(List<Point> points) {
            this.points.addAll(points);
            this.cumulative = new double[points.size()];
            for (int i = 1; i < points.size(); i++) {
                cumulative[i] = cumulative[i - 1] + Math.hypot(
                        points.get(i).x() - points.get(i - 1).x(),
                        points.get(i).y() - points.get(i - 1).y());
            }
            this.length = cumulative[points.size() - 1];
        }

        int size() {
            return points.size();
        }

        /** The point at a given distance along the route. */
        double[] pointAt(double distance) {
            if (size() == 1) {
                return new double[] {points.get(0).x(), points.get(0).y()};
            }
            double d = Math.max(0.0, Math.min(distance, length));
            int index = indexAt(distance);
            int previous = Math.max(0, index - 1);
            double span = cumulative[index] - cumulative[previous];
            double ratio = span <= 0.0 ? 0.0 : (d - cumulative[previous]) / span;
            Point a = points.get(previous);
            Point b = points.get(index);
            return new double[] {a.x() + ratio * (b.x() - a.x()), a.y() + ratio * (b.y() - a.y())};
        }

        /** The index of the point at a given distance along the route. */
        int indexAt(double distance) {
            int low = 0;
            int high = points.size() - 1;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (cumulative[middle] < distance) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low;
        }

        /**
         * The distance along the route of the projection of a world point.
         *
         * <p>A route that crosses itself has more than one valid projection
         * for the same point. When the candidates are equally close, the one
         * that continues the current progress wins, so the vehicle never
         * jumps to the crossing it happens to drive over.</p>
         */
        double project(double px, double py, double hint) {
            double minimum = Double.MAX_VALUE;
            for (int i = 0; i + 1 < size(); i++) {
                double distance = distanceToSegment(px, py, i);
                minimum = Math.min(minimum, distance);
            }
            double best = -1.0;
            double bestProgress = Double.MAX_VALUE;
            for (int i = 0; i + 1 < size(); i++) {
                if (distanceToSegment(px, py, i) > minimum + 1.0) {
                    continue;
                }
                double progress = progressOnSegment(px, py, i);
                double deviation = Math.abs(progress - hint);
                if (deviation < bestProgress) {
                    bestProgress = deviation;
                    best = progress;
                }
            }
            return best < 0.0 ? hint : best;
        }

        /** The distance of a world point to the segment of the route. */
        private double distanceToSegment(double px, double py, int index) {
            Point a = points.get(index);
            Point b = points.get(index + 1);
            double dx = b.x() - a.x();
            double dy = b.y() - a.y();
            double lengthSquared = (dx * dx) + (dy * dy);
            double ratio = 0.0;
            if (lengthSquared > 0.0) {
                ratio = (((px - a.x()) * dx) + ((py - a.y()) * dy)) / lengthSquared;
                ratio = Math.max(0.0, Math.min(1.0, ratio));
            }
            return Math.hypot(px - (a.x() + ratio * dx), py - (a.y() + ratio * dy));
        }

        /** The distance along the route of the projection on a segment. */
        private double progressOnSegment(double px, double py, int index) {
            Point a = points.get(index);
            Point b = points.get(index + 1);
            double dx = b.x() - a.x();
            double dy = b.y() - a.y();
            double lengthSquared = (dx * dx) + (dy * dy);
            double ratio = 0.0;
            if (lengthSquared > 0.0) {
                ratio = (((px - a.x()) * dx) + ((py - a.y()) * dy)) / lengthSquared;
                ratio = Math.max(0.0, Math.min(1.0, ratio));
            }
            return cumulative[index] + ratio * Math.sqrt(lengthSquared);
        }
    }

    public static void main(String[] args) throws Exception {
        Path output = Paths.get(args.length > 0 ? args[0] : "frames");
        Files.createDirectories(output);
        int frameLimit = args.length > 1 ? Integer.parseInt(args[1]) : 900;
        boolean recordCamera = args.length > 2 && Boolean.parseBoolean(args[2]);

        try (var client = new Client("localhost", 2000)) {
            client.setTimeout(Duration.ofSeconds(30));
            try (var world = client.getWorld()) {
                String mapName = world.getMapName();
                System.out.println("map: " + mapName);

                try (MapTopology map = world.getMap()) {
                    // -- 1. the topology of the road network ----------------
                    long topologyStart = System.nanoTime();
                    Topology topology = map.getTopology();
                    long topologyMillis = (System.nanoTime() - topologyStart) / 1_000_000L;

                    int segmentCount = topology.size();
                    List<double[]> topologyLines = new ArrayList<>(segmentCount);
                    for (var segment : topology.segments()) {
                        Location from = segment.previous().getTransform().location();
                        Location to = segment.next().getTransform().location();
                        topologyLines.add(new double[] {from.x(), from.y(), to.x(), to.y()});
                    }
                    topology.close();
                    System.out.printf(Locale.ROOT, "topology: %d segments in %d ms%n",
                            segmentCount, topologyMillis);

                    // -- 2. the geometry of every lane ------------------------
                    List<double[]> laneLines = new ArrayList<>();
                    try (WaypointList waypoints = map.generateWaypoints(SAMPLE_STEP)) {
                        laneLines.addAll(laneGeometry(waypoints));
                    }

                    // -- 3. the planned route --------------------------------
                    double[][] anchors = anchors(map);
                    int[] pair = pickPair(anchors);
                    Location origin = new Location(anchors[pair[0]][0], anchors[pair[0]][1], 0.0);
                    Location destination = new Location(anchors[pair[1]][0], anchors[pair[1]][1], 0.0);
                    System.out.printf(Locale.ROOT, "origin: %s%n", origin);
                    System.out.printf(Locale.ROOT, "destination: %s%n", destination);

                    Route route;
                    int plannedSteps;
                    long traceMillis;
                    try (GlobalRoutePlanner planner = new GlobalRoutePlanner(map, 2.0)) {
                        long traceStart = System.nanoTime();
                        List<RouteEntry> entries = planner.traceRoute(origin, destination);
                        traceMillis = (System.nanoTime() - traceStart) / 1_000_000L;
                        plannedSteps = entries.size();
                        route = sample(map, entries, origin);
                    }
                    if (route.size() < 2) {
                        throw new IllegalStateException("the planner returned no route");
                    }
                    System.out.printf(Locale.ROOT,
                            "route: %d planned steps, %d sampled points, %.1f m, traced in %d ms%n",
                            plannedSteps, route.size(), route.length, traceMillis);

                    // -- 4. the animation -----------------------------------
                    Renderer renderer = new Renderer(laneLines, topologyLines, route, mapName,
                            segmentCount, topologyMillis, traceMillis, plannedSteps);
                    record(world, route, origin, renderer, output, frameLimit, recordCamera);
                }
            }
        }
    }

    /** The geometry of every lane of the map, as a list of lines. */
    private static List<double[]> laneGeometry(WaypointList waypoints) {
        record Sample(double x, double y, int roadId, int sectionId, int laneId, double distance) {
        }
        java.util.Map<String, List<Sample>> lanes = new LinkedHashMap<>();
        for (int i = 0; i < waypoints.size(); i++) {
            Waypoint waypoint = waypoints.get(i);
            Location location = waypoint.getTransform().location();
            String key = waypoint.getRoadId() + "/" + waypoint.getSectionId() + "/" + waypoint.getLaneId();
            lanes.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(new Sample(location.x(), location.y(), waypoint.getRoadId(),
                            waypoint.getSectionId(), waypoint.getLaneId(), waypoint.getDistance()));
        }
        List<double[]> lines = new ArrayList<>();
        for (List<Sample> lane : lanes.values()) {
            lane.sort(Comparator.comparingDouble(Sample::distance));
            for (int i = 1; i < lane.size(); i++) {
                Sample a = lane.get(i - 1);
                Sample b = lane.get(i);
                if (Math.hypot(b.x() - a.x(), b.y() - a.y()) > SAMPLE_STEP * 1.5) {
                    continue;
                }
                lines.add(new double[] {a.x(), a.y(), b.x(), b.y()});
            }
        }
        return lines;
    }

    /** A sample of the road network, used to pick the ends of the route. */
    private static double[][] anchors(MapTopology map) {
        List<double[]> anchors = new ArrayList<>();
        try (WaypointList waypoints = map.generateWaypoints(SAMPLE_STEP)) {
            for (int i = 0; i < waypoints.size(); i++) {
                Waypoint waypoint = waypoints.get(i);
                if (waypoint.isJunction()) {
                    continue;
                }
                Location location = waypoint.getTransform().location();
                anchors.add(new double[] {location.x(), location.y()});
            }
        }
        return anchors.toArray(new double[0][]);
    }

    /**
     * Picks the two ends of the route: the pair of samples that is the
     * closest to the target length, so the animation is long enough to show
     * a few maneuvers and short enough to keep the file small.
     */
    private static int[] pickPair(double[][] points) {
        int best = 0;
        int second = 1;
        double bestScore = Double.MAX_VALUE;
        int stride = Math.max(1, points.length / 400);
        for (int i = 0; i < points.length; i += stride) {
            for (int j = i + 1; j < points.length; j += stride) {
                double distance = Math.hypot(points[i][0] - points[j][0], points[i][1] - points[j][1]);
                if (distance < TARGET_ROUTE_LENGTH * 0.6) {
                    continue;
                }
                double score = Math.abs(distance - TARGET_ROUTE_LENGTH);
                if (score < bestScore) {
                    bestScore = score;
                    best = i;
                    second = j;
                }
            }
        }
        return new int[] {best, second};
    }

    /**
     * Samples the planned route along the lanes, the way an agent driving
     * it would follow it, and classifies the maneuver of every sample.
     *
     * <p>The polyline starts at the first waypoint of the plan: the planner
     * projects the origin onto the road network and starts from the closest
     * node of the topology, which can be a few meters behind the origin.</p>
     */
    private static Route sample(MapTopology map, List<RouteEntry> entries, Location origin) {
        List<Point> points = new ArrayList<>();

        Waypoint previous = null;
        for (RouteEntry entry : entries) {
            Waypoint node = entry.waypoint();
            for (Waypoint sample : walk(previous, node)) {
                if (sample == previous && !points.isEmpty()) {
                    continue;
                }
                Transform transform = sample.getTransform();
                points.add(new Point(transform.location().x(), transform.location().y(),
                        yawOf(sample), sample.isJunction(), sample.getLaneId(), RoadOption.VOID,
                        sample.getRoadId(), sample.getSectionId()));
            }
            previous = node;
        }

        // the maneuver of every sample, with the same rules the planner uses
        List<Point> classified = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            Point point = points.get(i);
            RoadOption option = RoadOption.VOID;
            if (i > 0) {
                option = classify(points.get(i - 1), point);
            }
            classified.add(new Point(point.x(), point.y(), point.yaw(), point.junction(),
                    point.laneId(), option, point.roadId(), point.sectionId()));
        }
        return new Route(classified);
    }

    /**
     * The classification of the maneuver between two samples of the route.
     * It mirrors the rules of {@code GlobalRoutePlanner}: a turn at a
     * junction, a lane change when the lane identifier changes and a plain
     * lane following otherwise.
     */
    private static RoadOption classify(Point from, Point to) {
        if (from.junction() || to.junction()) {
            double delta = normalizeDegrees(to.yaw() - from.yaw());
            if (Math.abs(delta) < 35.0) {
                return RoadOption.STRAIGHT;
            }
            return delta > 0.0 ? RoadOption.RIGHT : RoadOption.LEFT;
        }
        if (from.laneId() == to.laneId()) {
            return RoadOption.LANEFOLLOW;
        }
        double radians = Math.toRadians(from.yaw());
        double rightX = -Math.sin(radians);
        double rightY = Math.cos(radians);
        double lateral = (to.x() - from.x()) * rightX + (to.y() - from.y()) * rightY;
        return lateral > 0.0 ? RoadOption.CHANGELANERIGHT : RoadOption.CHANGELANELEFT;
    }

    private static double yawOf(Waypoint waypoint) {
        Transform transform = waypoint.getTransform();
        return transform == null || transform.rotation() == null ? 0.0 : transform.rotation().yaw();
    }

    /**
     * Walks the lane from a waypoint to a target, sampling it every
     * {@link #SAMPLE_STEP} meters.
     */
    private static List<Waypoint> walk(Waypoint start, Waypoint target) {
        List<Waypoint> samples = new ArrayList<>();
        if (start == null || target == null) {
            return samples;
        }
        Location from = start.getTransform().location();
        Location to = target.getTransform().location();
        double total = Math.hypot(to.x() - from.x(), to.y() - from.y());
        if (total < SAMPLE_STEP) {
            samples.add(target);
            return samples;
        }
        Waypoint cursor = start;
        double walked = 0.0;
        for (int i = 0; i < 600 && walked < total; i++) {
            WaypointList next = cursor.next(SAMPLE_STEP);
            if (next == null || next.isEmpty()) {
                break;
            }
            Waypoint best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int k = 0; k < next.size(); k++) {
                Location location = next.get(k).getTransform().location();
                double distance = Math.hypot(location.x() - to.x(), location.y() - to.y());
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = next.get(k);
                }
            }
            if (best == null) {
                break;
            }
            samples.add(best);
            walked += SAMPLE_STEP;
            cursor = best;
            if (bestDistance < SAMPLE_STEP * 1.2) {
                break;
            }
        }
        samples.add(target);
        return samples;
    }

    /**
     * Drives the vehicle along the planned route and writes the frames.
     */
    private static void record(World world, Route route, Location origin, Renderer renderer,
                               Path output, int frameLimit, boolean recordCamera)
            throws Exception {
        BlueprintLibrary blueprints = world.getBlueprintLibrary();
        Blueprint blueprint = blueprints.find("vehicle.tesla.model3");
        if (blueprint == null) {
            blueprint = blueprints.filter("vehicle.*").get(0);
        }
        blueprint.setAttribute("role_name", "planner");

        // Leftovers of a previous run still stand where the route starts.
        try (var actors = world.getActors()) {
            for (int i = 0; i < actors.size(); i++) {
                var actor = actors.get(i);
                if ("vehicle.tesla.model3".equals(actor.getTypeId())) {
                    actor.destroy();
                }
            }
        }
        Thread.sleep(500);

        Transform spawn = new Transform(new Location(origin.x(), origin.y(), origin.z() + 0.6),
                new Rotation(0.0, 0.0, 0.0));
        Vehicle vehicle = null;
        // The first point of the route can be occupied by the traffic; the
        // next ones of the polyline are on the same lane, a couple of meters
        // away, so one of them is free.
        for (int i = 0; i < Math.min(40, route.size()) && vehicle == null; i++) {
            Point point = route.points.get(i);
            Transform candidate = new Transform(new Location(point.x(), point.y(), 0.6),
                    new Rotation(0.0, point.yaw(), 0.0));
            vehicle = world.trySpawnVehicle(blueprint, candidate);
            if (vehicle == null) {
                Thread.sleep(200);
            }
        }        if (vehicle == null) {
            throw new IllegalStateException("could not spawn the vehicle at " + origin);
        }

        // The client reads the state of the actors from the last frame it
        // received: a freshly spawned actor only shows up in the next one.
        // Reading the transform before that returns the origin.
        for (int i = 0; i < 60; i++) {
            Thread.sleep(50);
            Location location = vehicle.getTransform().location();
            if (location.x() != 0.0 || location.y() != 0.0) {
                break;
            }
        }

        Camera camera = null;
        if (recordCamera) {
            camera = world.spawnRgbCamera(vehicle,
                    new Transform(new Location(-9.0, 0.0, 4.0), new Rotation(-12.0, 0.0, 0.0)),
                    640, 360, 75.0);
        }

        StringBuilder log = new StringBuilder();
        log.append("map,planned steps,sampled points,route length (m),topology segments,"
                + "topology ms,trace ms,frames,distance driven (m)\n");

        long start = System.nanoTime();
        double previousX = origin.x();
        double previousY = origin.y();
        long previousTime = start;
        long windowStart = start;
        double windowDistance = 0.0;
        double speed = 0.0;
        double traveled = 0.0;
        int frame = 0;

        try {
            while (frame < frameLimit) {
                Transform transform = vehicle.getTransform();
                Location location = transform.location();
                double yaw = transform.rotation().yaw();

                traveled = route.project(location.x(), location.y(), traveled);
                double[] target = route.pointAt(traveled + lookahead(speed));
                double targetYaw = Math.toDegrees(Math.atan2(target[1] - location.y(), target[0] - location.x()));
                double error = normalizeDegrees(targetYaw - yaw);
                double steer = Math.max(-1.0, Math.min(1.0, error * 0.45));
                double throttle = Math.abs(error) > 40.0 ? 0.25 : 1.0;

                vehicle.applyControl(new VehicleControl().throttle((float) throttle).steer((float) steer));

                long now = System.nanoTime();
                windowDistance += Math.hypot(location.x() - previousX, location.y() - previousY);
                previousX = location.x();
                previousY = location.y();
                if (now - windowStart > 400_000_000L) {
                    speed = windowDistance / ((now - windowStart) / 1_000_000_000.0);
                    windowDistance = 0.0;
                    windowStart = now;
                }

                int index = route.indexAt(traveled);
                double lateral = lateralOffset(location.x(), location.y(), yaw, route, traveled + 20.0);

                BufferedImage image = renderer.render(location.x(), location.y(), yaw,
                        traveled, index, lateral, speed);
                ImageIO.write(image, "png",
                        output.resolve(String.format(Locale.ROOT, "frame_%04d.png", frame)).toFile());

                if (camera != null) {
                    CameraImage image2 = camera.pollImage(2000);
                    if (image2 != null) {
                        // the frames come as ARGB: the JPEG writer of the JDK
                        // does not support an alpha channel and fails
                        // silently, so the image is flattened to RGB first.
                        BufferedImage argb = image2.toBufferedImage();
                        BufferedImage rgb = new BufferedImage(argb.getWidth(), argb.getHeight(),
                                BufferedImage.TYPE_INT_RGB);
                        Graphics2D graphics = rgb.createGraphics();
                        graphics.drawImage(argb, 0, 0, null);
                        graphics.dispose();
                        ImageIO.write(rgb, "jpg",
                                output.resolve(String.format(Locale.ROOT, "camera_%04d.jpg", frame)).toFile());
                    }
                }

                if (frame % 30 == 0) {
                    System.out.printf(Locale.ROOT, "frame %d: %.1f m / %.1f m, %.1f km/h%n",
                            frame, traveled, route.length, speed * 3.6);
                }

                frame++;
                if (traveled >= route.length * 0.97) {
                    break;
                }
                Thread.sleep(28);
            }
        } finally {
            if (camera != null) {
                camera.destroy();
            }
            vehicle.destroy();
        }

        log.append(String.format(Locale.ROOT, "%s,%d,%d,%.1f,%d,%d,%d,%d,%.1f%n",
                renderer.mapName, renderer.plannedSteps, route.size(), route.length,
                renderer.segmentCount, renderer.topologyMillis, renderer.traceMillis, frame, traveled));
        Files.writeString(output.resolve("route.log"), log.toString(), StandardCharsets.UTF_8);

        System.out.printf(Locale.ROOT, "done: %d frames, %.1f m driven%n", frame, traveled);
    }

    /**
     * The lookahead of the pure pursuit: the further the vehicle goes, the
     * further ahead it aims, so it does not cut the corners.
     */
    private static double lookahead(double speed) {
        return Math.max(LOOKAHEAD, Math.min(28.0, LOOKAHEAD + speed * 1.1));
    }

    /**
     * The lateral offset of a point of the route relative to the heading of
     * the vehicle -- the same computation as the planner uses.
     */
    private static double lateralOffset(double x, double y, double yaw, Route route, double distance) {
        double[] point = route.pointAt(distance);
        double radians = Math.toRadians(yaw);
        double rightX = -Math.sin(radians);
        double rightY = Math.cos(radians);
        return (point[0] - x) * rightX + (point[1] - y) * rightY;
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

    /** The color of a maneuver in the animation. */    private static Color colorOf(RoadOption option) {
        if (option == null) {
            return ROUTE_LANE;
        }
        return switch (option) {
            case LEFT -> ROUTE_LEFT;
            case RIGHT -> ROUTE_RIGHT;
            case CHANGELANELEFT, CHANGELANERIGHT -> ROUTE_LANE_CHANGE;
            default -> ROUTE_LANE;
        };
    }

    // ---- the renderer ----------------------------------------------------

    /**
     * Draws the schematic view: the road network of the map in the
     * background, the topology graph the planner searches on, the planned
     * route on top of it and the live values of the API in the panel on the
     * right.
     */
    private static final class Renderer {

        private final BufferedImage background;
        private final Route route;
        private final String mapName;
        private final int segmentCount;
        private final long topologyMillis;
        private final long traceMillis;
        private final int plannedSteps;

        private final double scale;
        private final double centerX;
        private final double centerY;
        private final int junctions;

        Renderer(List<double[]> laneLines, List<double[]> topologyLines, Route route, String mapName,
                 int segmentCount, long topologyMillis, long traceMillis, int plannedSteps) {
            this.route = route;
            this.mapName = mapName;
            this.segmentCount = segmentCount;
            this.topologyMillis = topologyMillis;
            this.traceMillis = traceMillis;
            this.plannedSteps = plannedSteps;

            double minX = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double minY = Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            for (Point point : route.points) {
                minX = Math.min(minX, point.x());
                maxX = Math.max(maxX, point.x());
                minY = Math.min(minY, point.y());
                maxY = Math.max(maxY, point.y());
            }
            // a margin around the route, so the streets around it are visible
            double marginX = Math.max(20.0, (maxX - minX) * 0.12);
            double marginY = Math.max(20.0, (maxY - minY) * 0.12);
            minX -= marginX;
            maxX += marginX;
            minY -= marginY;
            maxY += marginY;
            centerX = (minX + maxX) / 2.0;
            centerY = (minY + maxY) / 2.0;
            double margin = 14.0;
            scale = Math.min((MAP_WIDTH - margin) / Math.max(1.0, maxX - minX),
                    (MAP_HEIGHT - margin) / Math.max(1.0, maxY - minY));

            int junctionCount = 0;
            for (Point point : route.points) {
                if (point.junction()) {
                    junctionCount++;
                }
            }
            this.junctions = junctionCount;

            this.background = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = background.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(MAP_BACKGROUND);
            graphics.fillRect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);

            graphics.setColor(LANE_COLOR);
            graphics.setStroke(new BasicStroke(1.0f));
            for (double[] line : laneLines) {
                graphics.draw(new Line2D.Double(projectX(line[0]), projectY(line[1]),
                        projectX(line[2]), projectY(line[3])));
            }
            graphics.setColor(TOPOLOGY_COLOR);
            graphics.setStroke(new BasicStroke(1.6f));
            for (double[] line : topologyLines) {
                graphics.draw(new Line2D.Double(projectX(line[0]), projectY(line[1]),
                        projectX(line[2]), projectY(line[3])));
            }
            graphics.dispose();
        }

        private double projectX(double x) {
            return MAP_WIDTH / 2.0 + (x - centerX) * scale;
        }

        private double projectY(double y) {
            return MAP_HEIGHT / 2.0 - (y - centerY) * scale;
        }

        BufferedImage render(double carX, double carY, double yaw, double traveled,
                             int index, double lateral, double speed) {
            BufferedImage image = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            graphics.drawImage(background, 0, 0, null);

            // -- the planned route ------------------------------------------
            graphics.setStroke(new BasicStroke(2.0f));
            for (int i = 1; i < route.size(); i++) {
                Point a = route.points.get(i - 1);
                Point b = route.points.get(i);
                graphics.setColor(colorOf(b.option()));
                graphics.draw(new Line2D.Double(projectX(a.x()), projectY(a.y()),
                        projectX(b.x()), projectY(b.y())));
            }

            // -- the part already driven -----------------------------------
            graphics.setColor(TRAVELED_COLOR);
            graphics.setStroke(new BasicStroke(3.0f));
            Path2D drivenPath = new Path2D.Double();
            drivenPath.moveTo(projectX(route.points.get(0).x()), projectY(route.points.get(0).y()));
            for (int i = 1; i <= index && i < route.size(); i++) {
                Point point = route.points.get(i);
                drivenPath.lineTo(projectX(point.x()), projectY(point.y()));
            }
            graphics.draw(drivenPath);

            // -- the junctions of the route --------------------------------
            graphics.setColor(JUNCTION_COLOR);
            for (int i = 1; i < route.size(); i++) {
                Point point = route.points.get(i);
                if (!point.junction()) {
                    continue;
                }
                double x = projectX(point.x());
                double y = projectY(point.y());
                graphics.fill(new Ellipse2D.Double(x - 2.5, y - 2.5, 5.0, 5.0));
            }

            // -- the start, the goal and the car ---------------------------
            graphics.setColor(START_COLOR);
            graphics.fill(new Ellipse2D.Double(projectX(route.points.get(0).x()) - 4.0,
                    projectY(route.points.get(0).y()) - 4.0, 8.0, 8.0));
            Point last = route.points.get(route.size() - 1);
            graphics.setColor(GOAL_COLOR);
            graphics.fill(new Ellipse2D.Double(projectX(last.x()) - 4.0, projectY(last.y()) - 4.0, 8.0, 8.0));

            drawCar(graphics, carX, carY, yaw);

            // -- the legend and the title ----------------------------------
            graphics.setColor(HUD_DIM);
            graphics.setFont(font(11, Font.PLAIN));
            graphics.drawString(mapName.replace("Carla/Maps/", "") + "  -  road network and topology", 12, 20);
            int legendX = 12;
            int legendY = CANVAS_HEIGHT - 16;
            legendX = legend(graphics, legendX, legendY, ROUTE_LANE, "straight");
            legendX = legend(graphics, legendX, legendY, ROUTE_RIGHT, "right");
            legendX = legend(graphics, legendX, legendY, ROUTE_LEFT, "left");
            legendX = legend(graphics, legendX, legendY, ROUTE_LANE_CHANGE, "lane change");
            legend(graphics, legendX, legendY, TRAVELED_COLOR, "driven");

            // -- the panel on the right ------------------------------------
            graphics.setColor(HUD_BACKGROUND);
            graphics.fillRect(MAP_WIDTH, 0, HUD_WIDTH, CANVAS_HEIGHT);
            graphics.setColor(HUD_RULE);
            graphics.fillRect(MAP_WIDTH, 0, 1, CANVAS_HEIGHT);

            int x = MAP_WIDTH + 14;
            int y = 24;
            graphics.setColor(HUD_TEXT);
            graphics.setFont(font(13, Font.BOLD));
            graphics.drawString("carla-simulator-javacpp", x, y);
            y += 16;
            graphics.setColor(HUD_DIM);
            graphics.setFont(font(11, Font.PLAIN));
            graphics.drawString("0.3.0  CARLA via JavaCPP", x, y);

            y += 18;
            rule(graphics, x, y, HUD_WIDTH - 28);
            y += 18;

            graphics.setColor(HUD_ACCENT);
            graphics.setFont(font(12, Font.BOLD));
            graphics.drawString("MapTopology.getTopology()", x, y);
            y += 16;
            graphics.setColor(HUD_TEXT);
            graphics.setFont(font(11, Font.PLAIN));
            graphics.drawString("segments", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%,d", segmentCount), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("fetched in", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%d ms", topologyMillis), x + 92, y);

            y += 18;
            rule(graphics, x, y, HUD_WIDTH - 28);
            y += 18;

            graphics.setColor(HUD_ACCENT);
            graphics.setFont(font(12, Font.BOLD));
            graphics.drawString("GlobalRoutePlanner", x, y);
            y += 16;
            graphics.setColor(HUD_TEXT);
            graphics.setFont(font(11, Font.PLAIN));
            graphics.drawString("new (map, 2.0)", x, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("traceRoute()", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%,d steps", plannedSteps), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("length", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%.1f m", route.length), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("sampled at", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%.1f m", SAMPLE_STEP), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("junctions", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%d", junctions), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("traced in", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%d ms", traceMillis), x + 92, y);

            y += 18;
            rule(graphics, x, y, HUD_WIDTH - 28);
            y += 18;

            graphics.setColor(HUD_ACCENT);
            graphics.setFont(font(12, Font.BOLD));
            graphics.drawString("driving", x, y);
            y += 16;
            graphics.setColor(HUD_TEXT);
            graphics.setFont(font(11, Font.PLAIN));
            graphics.drawString("step", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%d / %d", index, route.size()), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("lateral", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%+.2f m", lateral), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("speed", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%.1f km/h", speed * 3.6), x + 92, y);
            y += 14;
            graphics.setColor(HUD_TEXT);
            graphics.drawString("distance", x, y);
            y += 14;
            graphics.setColor(HUD_DIM);
            graphics.drawString(String.format(Locale.ROOT, "%.1f m", traveled), x + 92, y);

            graphics.dispose();
            return image;
        }

        private void drawCar(Graphics2D graphics, double x, double y, double yaw) {
            double px = projectX(x);
            double py = projectY(y);
            graphics.setColor(CAR_COLOR);
            Path2D car = new Path2D.Double();
            car.moveTo(9.0, 0.0);
            car.lineTo(-6.0, 5.0);
            car.lineTo(-3.5, 0.0);
            car.lineTo(-6.0, -5.0);
            car.closePath();
            AffineTransform transform = AffineTransform.getTranslateInstance(px, py);
            // the screen y axis points down, the world one points up: the yaw of
            // the vehicle is negated to keep the arrow on its heading
            transform.rotate(Math.toRadians(-yaw));
            graphics.fill(transform.createTransformedShape(car));
            graphics.setColor(Color.WHITE);
            graphics.setStroke(new BasicStroke(1.0f));
            graphics.draw(transform.createTransformedShape(car));
        }

        private int legend(Graphics2D graphics, int x, int y, Color color, String label) {
            graphics.setColor(color);
            graphics.fillRect(x, y - 7, 14, 3);
            graphics.setColor(HUD_DIM);
            graphics.drawString(label, x + 18, y);
            return x + 24 + graphics.getFontMetrics().stringWidth(label);
        }

        private void rule(Graphics2D graphics, int x, int y, int width) {
            graphics.setColor(HUD_RULE);
            graphics.fillRect(x, y, width, 1);
        }

        private static Font font(int size, int style) {
            return new Font("Consolas", style, size);
        }
    }
}
