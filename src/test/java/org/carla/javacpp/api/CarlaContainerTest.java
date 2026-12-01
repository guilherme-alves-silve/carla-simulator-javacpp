package org.carla.javacpp.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.Ports;
import org.bytedeco.javacpp.Loader;
import org.carla.javacpp.agents.navigation.GlobalRoutePlanner;
import org.carla.javacpp.agents.navigation.GlobalRoutePlanner.RoadOption;
import org.carla.javacpp.binding.CarlaNative;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.ContainerLaunchException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.WaitStrategy;
import org.testcontainers.containers.wait.strategy.WaitStrategyTarget;
import org.testcontainers.utility.DockerImageName;

/**
 * Runs the API against a real CARLA server started as a container.
 *
 * <p>The tests do not need a simulator running on the host: the server
 * of the official image is started by Testcontainers and the tests talk
 * to it through the mapped port.</p>
 *
 * <pre>
 * mvn -Pnative test
 * </pre>
 *
 * <p>The class is skipped, and not failed, when the environment cannot
 * run it: the assumption of {@link #startTheServer()} needs Docker and
 * the native library of this platform. The other tests of the suite
 * keep running either way.</p>
 *
 * <p>The image is about 8.6 GB and is pulled on the first run. It can be
 * changed with {@code -Dcarla.container.image=<image>}, and the Docker
 * runtime used for it with {@code -Dcarla.container.runtime=<runtime>}
 * (an empty value uses the default runtime of the daemon).</p>
 *
 * <p>The server needs the Vulkan driver of the NVIDIA card: the
 * {@code nvidia_icd.json} of the host. Without it the renderer of
 * Unreal falls back to the software Vulkan of the image, the log of the
 * container says {@code lavapipe is not a conformant vulkan
 * implementation}, and the first world never arrives. The tests then
 * fail instead of being skipped, because the server does answer on the
 * RPC port: the symptom is an actor whose transform stays at the
 * origin. On WSL2 the ICD comes with the NVIDIA driver installed in the
 * distribution, not with the container runtime alone.</p>
 */
final class CarlaContainerTest {

    private static final int RPC_PORT = 2000;
    private static final int STREAMING_PORT = 2001;
    private static final int SECOND_STREAMING_PORT = 2002;
    private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(15);
    private static final Duration CLIENT_TIMEOUT = Duration.ofMinutes(2);
    private static final long SHM_SIZE = 8L * 1024 * 1024 * 1024;

    private static final GenericContainer<?> CARLA = carlaContainer();

    /**
     * One client for the whole class: the world is delivered through the
     * streaming connection and the first frame of the server takes a
     * while to be rendered when it has no GPU.
     */
    private static Client client;

    private static GenericContainer<?> carlaContainer() {
        var container = new GenericContainer<>(DockerImageName.parse(
                System.getProperty("carla.container.image", "carlasim/carla:0.9.16")))
                .withExposedPorts(RPC_PORT, STREAMING_PORT, SECOND_STREAMING_PORT)
                // The server renders without a display: the offscreen
                // renderer is the only one that works in a container.
                .withCommand("/bin/bash", "CarlaUE4.sh", "-RenderOffScreen", "-nosound",
                        "-quality-level=Low")
                .withEnv("NVIDIA_VISIBLE_DEVICES", "all")
                .withEnv("NVIDIA_DRIVER_CAPABILITIES", "all")
                // Without it the server aborts looking for the runtime
                // directory of the sound system.
                .withEnv("XDG_RUNTIME_DIR", "/tmp")
                .withCreateContainerCmdModifier(cmd -> cmd.withHostConfig(
                        cmd.getHostConfig().withShmSize(SHM_SIZE)))
                // The client of CARLA always looks for the streaming
                // server on the port 2001 of the host, whatever the port
                // of the RPC is, and the second client on the port 2002.
                // The world is delivered through that connection: if it
                // is not reachable, the client never gets the world. The
                // two ports of the streaming are therefore published on
                // the same numbers of the host, while the RPC keeps a
                // random one.
                .withCreateContainerCmdModifier(cmd -> {
                    var hostConfig = cmd.getHostConfig();
                    var ports = hostConfig.getPortBindings() == null
                            ? new Ports() : hostConfig.getPortBindings();
                    ports.bind(ExposedPort.tcp(STREAMING_PORT),
                            Ports.Binding.bindPort(STREAMING_PORT));
                    ports.bind(ExposedPort.tcp(SECOND_STREAMING_PORT),
                            Ports.Binding.bindPort(SECOND_STREAMING_PORT));
                    hostConfig.withPortBindings(ports);
                })
                .waitingFor(new CarlaServerReady());

        // The simulator renders with the GPU: the nvidia runtime of the
        // daemon exposes it to the container. The daemon may not have it
        // (Windows with WSL, for instance): the server then renders with
        // the software Vulkan of the image, which is slow but works.
        String runtime = containerRuntime();
        if (runtime != null) {
            container.withCreateContainerCmdModifier(cmd -> cmd.withHostConfig(
                    cmd.getHostConfig().withRuntime(runtime)));
        }
        return container;
    }

    /**
     * The runtime of the container: the one of the system property, the
     * nvidia one when the daemon has it, or the default one of the
     * daemon.
     */
    private static String containerRuntime() {
        String configured = System.getProperty("carla.container.runtime");
        if (configured != null) {
            return configured.isBlank() ? null : configured;
        }
        try {
            var runtimes = DockerClientFactory.instance().client().infoCmd().exec().getRuntimes();
            if (runtimes != null && runtimes.containsKey("nvidia")) {
                return "nvidia";
            }
        } catch (Exception exception) {
            // the daemon may not answer the info command: the default
            // runtime of the daemon is fine
        }
        return null;
    }

    /**
     * Starts the server and connects to it.
     *
     * <p>The two assumptions are the gate of the class: without Docker
     * there is no server to talk to, and without the native library of
     * this platform the client cannot load it. A failed assumption skips
     * the tests instead of failing them, so the suite still runs on a
     * machine that has neither.</p>
     */
    @BeforeAll
    static void startTheServer() {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "Docker is not available: the CARLA container tests are skipped");
        assumeTrue(nativeLibraryIsBuilt(),
                "the native library was not built for this platform: run the tests with -Pnative");

        CARLA.start();

        client = new Client(CARLA.getHost(), CARLA.getMappedPort(RPC_PORT));
        client.setTimeout(CLIENT_TIMEOUT);
    }

    /**
     * Whether the native library of this platform is on the classpath.
     *
     * <p>It is built by the {@code native} profile and lands in the
     * output directory of the project; the main jar leaves it out on
     * purpose, because the platform jar carries it.</p>
     */
    private static boolean nativeLibraryIsBuilt() {
        String platform = Loader.getPlatform();
        String file = platform.startsWith("windows") ? "jniCarlaNative.dll" : "libjniCarlaNative.so";
        return CarlaNative.class.getResource(
                "/org/carla/javacpp/binding/" + platform + "/" + file) != null;
    }

    @AfterAll
    static void stopTheServer() {
        if (client != null) {
            client.close();
            client = null;
        }
        if (CARLA.isRunning()) {
            CARLA.stop();
        }
    }

    @Test
    void readsTheWorldAndTheMap() {
        try (var world = client.getWorld()) {
            assertNotNull(world.getMapName());
            assertFalse(world.getSpawnPoints().isEmpty());

            try (var map = world.getMap()) {
                assertNotNull(map.getName());
                assertNotNull(map.getWaypoint(world.getSpawnPoints().get(0).location()));
            }
        }
    }

    @Test
    void readsTheTopologyOfTheRoadNetwork() {
        try (var world = client.getWorld();
             var map = world.getMap();
             var topology = map.getTopology()) {
            assertTrue(topology.size() > 0);

            var segment = topology.segments().get(0);
            assertNotNull(segment.previous());
            assertNotNull(segment.next());
            assertNotEquals(segment.previous().getId(), segment.next().getId());
        }
    }

    @Test
    void plansARouteBetweenTwoSpawnPoints() {
        try (var world = client.getWorld();
             var map = world.getMap()) {
            var spawnPoints = world.getSpawnPoints();
            var origin = spawnPoints.get(0).location();
            var destination = spawnPoints.get(spawnPoints.size() - 1).location();

            try (var planner = new GlobalRoutePlanner(map, 2.0)) {
                var route = planner.traceRoute(origin, destination);

                assertFalse(route.isEmpty());
                assertEquals(RoadOption.VOID, route.get(0).roadOption());
                assertNotNull(route.get(route.size() - 1).waypoint().getTransform());
            }
        }
    }

    @Test
    void spawnsAVehicleAndListsItAmongTheActors() throws InterruptedException {
        try (var world = client.getWorld();
             var blueprints = world.getBlueprintLibrary()) {
            var spawnPoint = world.getSpawnPoints().get(0);
            var blueprint = blueprints.find("vehicle.tesla.model3");
            assertNotNull(blueprint);

            try (var vehicle = world.spawnVehicle(blueprint, spawnPoint)) {
                // The state of an actor is read from the last frame the
                // client received: the vehicle shows up on the next one.
                var location = vehicle.getTransform().location();
                for (int i = 0; i < 200 && location.x() == 0.0 && location.y() == 0.0; i++) {
                    Thread.sleep(100);
                    location = vehicle.getTransform().location();
                }

                assertNotEquals(0.0, location.x());
                assertEquals(spawnPoint.location().x(), location.x(), 5.0);
                assertEquals(spawnPoint.location().y(), location.y(), 5.0);

                try (var actors = world.getActors()) {
                    assertTrue(actors.stream().anyMatch(actor -> actor.getId() == vehicle.getId()));
                }
            }
        }
    }

    @Test
    void spawnsAWalkerAndDrivesIt() throws InterruptedException {
        try (var world = client.getWorld();
             var blueprints = world.getBlueprintLibrary()) {
            var location = world.getRandomLocationFromNavigation();
            assertTrue(location.isPresent());

            var blueprint = blueprints.find("walker.pedestrian.0001");
            assertNotNull(blueprint);

            try (var walker = world.trySpawnWalker(blueprint,
                    new Transform(location.get(), new Rotation(0.0, 0.0, 0.0)))) {
                assertNotNull(walker);
                walker.applyControl(WalkerControl.forward(1.0f));

                // The control is read from the last frame the client
                // received, so it only shows up on the next one.
                var control = walker.getWalkerControl();
                for (int i = 0; i < 100 && Math.abs(control.directionX() - 1.0f) > 1.0e-6; i++) {
                    Thread.sleep(100);
                    control = walker.getWalkerControl();
                }
                assertEquals(1.0f, control.directionX(), 1.0e-6);
            }
        }
    }

    @Test
    void readsTheSpectatorAndMovesIt() {
        try (var world = client.getWorld();
             var spectator = world.getSpectator()) {
            assertNotNull(spectator);
            // The spectator is a regular actor of the world, registered
            // under the type id "spectator". The server assigns its id,
            // so it is not always 0.
            assertEquals("spectator", spectator.getTypeId());

            var byId = world.getActor(spectator.getId());
            assertNotNull(byId);
            assertEquals("spectator", byId.getTypeId());
            assertTrue(spectator.isAlive());

            var before = spectator.getTransform();
            assertNotNull(before);

            var moved = new Transform(
                    new Location(before.location().x() + 5.0, before.location().y(), before.location().z()),
                    before.rotation());
            spectator.setTransform(moved);

            // The change lands on the next frame the client receives.
            for (int i = 0; i < 100; i++) {
                var now = spectator.getTransform();
                if (Math.abs(now.location().x() - moved.location().x()) < 1.0) {
                    return;
                }
                Thread.sleep(100);
            }
            fail("the spectator did not move");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting for the spectator");
        }
    }

    @Test
    void walksAPedestrianWithTheAiController() {
        try (var world = client.getWorld();
             var blueprints = world.getBlueprintLibrary()) {
            var location = world.getRandomLocationFromNavigation();
            assertTrue(location.isPresent());

            var walkerBlueprint = blueprints.find("walker.pedestrian.0001");
            var controllerBlueprint = blueprints.find("controller.ai.walker");
            assertNotNull(walkerBlueprint);
            assertNotNull(controllerBlueprint);

            try (var walker = world.trySpawnWalker(walkerBlueprint,
                    new Transform(location.get(), new Rotation(0.0, 0.0, 0.0)))) {
                assertNotNull(walker);

                // The controller has to be created with the walker it
                // drives as its parent, otherwise the server refuses to
                // start it ("not attached to walker").
                try (var controller = world.trySpawnWalkerController(controllerBlueprint,
                        walker.getTransform(), walker)) {
                    assertNotNull(controller);

                    var driven = controller.getWalker();
                    assertNotNull(driven);
                    assertEquals(walker.getId(), driven.getId());

                    // The walker only joins the navigation mesh when the
                    // controller starts, so the speed and the target
                    // come after start().
                    controller.start();
                    controller.setMaxSpeed(1.4f);

                    var destination = world.getRandomLocationFromNavigation();
                    assertTrue(destination.isPresent());
                    controller.goToLocation(destination.get());
                }
            }
        }
    }

    @Test
    void listsTheMapsAndTheVersionOfTheServer() {
        var maps = client.getAvailableMaps();

        assertFalse(maps.isEmpty());
        assertTrue(maps.stream().anyMatch(map -> map.contains("Town")));
        assertNotNull(client.getServerVersion());
        assertNotNull(client.getClientVersion());
    }

    @Test
    void readsAnActorOfTheWorldByItsId() {
        try (var world = client.getWorld();
             var actors = world.getActors()) {
            assertTrue(actors.size() > 0);

            var id = actors.get(0).getId();
            try (var actor = world.getActor(id)) {
                assertNotNull(actor);
                assertEquals(id, actor.getId());
            }

            assertNull(world.getActor(999_999L));
        }
    }

    @Test
    void drawsShapesAndTextInTheWorld() {
        try (var world = client.getWorld();
             var debug = world.getDebugHelper()) {
            var spawnPoints = world.getSpawnPoints();
            assertFalse(spawnPoints.isEmpty());

            var origin = spawnPoints.get(0).location();
            var destination = spawnPoints.get(spawnPoints.size() - 1).location();

            // The shapes are drawn by the server, so the client gets no
            // answer back: the test is that the calls are accepted.
            debug.drawPoint(origin, 1.0f, Color.green(), 10.0f, true);
            debug.drawLine(origin, destination, 0.5f, Color.yellow(), 10.0f, true);
            debug.drawArrow(origin, destination, 0.5f, 1.0f, Color.blue(), 10.0f, true);
            debug.drawString(new Location(origin.x(), origin.y(), origin.z() + 5.0), "debug helper");

            // The defaults keep the shape forever, which is the other
            // side of the same coin.
            debug.drawPoint(origin);
            debug.drawLine(origin, destination);
            debug.drawArrow(origin, destination);
            debug.drawString(new Location(origin.x(), origin.y(), origin.z() + 8.0), "defaults");

            debug.clearDebugShapes();
            debug.clearDebugStrings();
        }
    }

    /**
     * Waits for the server to answer: the port is open a little before
     * the RPC server is ready, so the client itself is the probe.
     */
    private static final class CarlaServerReady implements WaitStrategy {

        private Duration startupTimeout = STARTUP_TIMEOUT;

        @Override
        public void waitUntilReady(WaitStrategyTarget target) {
            long deadline = System.currentTimeMillis() + startupTimeout.toMillis();
            Throwable last = null;
            while (System.currentTimeMillis() < deadline) {
                try (var client = new Client(target.getHost(), target.getMappedPort(RPC_PORT))) {
                    // The server loads the map before it answers, and that
                    // takes a while without a GPU.
                    client.setTimeout(CLIENT_TIMEOUT);
                    try (var world = client.getWorld()) {
                        world.getMapName();
                        return;
                    }
                } catch (Exception exception) {
                    last = exception;
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new ContainerLaunchException("interrupted while waiting for CARLA", interrupted);
                    }
                }
            }
            throw new ContainerLaunchException(
                    "the CARLA server did not answer within " + startupTimeout, last);
        }

        @Override
        public WaitStrategy withStartupTimeout(Duration timeout) {
            this.startupTimeout = timeout;
            return this;
        }
    }
}
