package org.carla.javacpp.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;

import org.bytedeco.javacpp.Loader;
import org.carla.javacpp.binding.CarlaNative;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pins the lifetime contract of the actors against a real CARLA server.
 *
 * <p>Closing an actor destroys it on the server and releases the
 * native handle, so a try-with-resources block leaves the simulation
 * clean. The destruction happens once: destroying an actor that was
 * already destroyed raises {@link CarlaException}, and closing it
 * again only releases the handle.</p>
 *
 * <pre>
 * mvn test -Dcarla.host=127.0.0.1 -Dcarla.port=2000
 * </pre>
 *
 * <p>The class is skipped, and not failed, when no server answers:
 * the assumption of {@link #connectToTheServer()} needs a CARLA
 * simulator listening on the given host and port. The other tests of
 * the suite keep running either way.</p>
 */
final class ActorLifecycleTest {

    private static final String HOST = System.getProperty("carla.host", "127.0.0.1");
    private static final int PORT = Integer.getInteger("carla.port", 2000);
    private static final long VANISHING_TIMEOUT_MILLIS = 10_000L;

    private static Client client;

    @BeforeAll
    static void connectToTheServer() {
        assumeTrue(nativeLibraryIsBuilt(),
                "the native library was not built for this platform: run the tests with -Pnative");
        try {
            var candidate = new Client(HOST, PORT);
            candidate.setTimeout(Duration.ofSeconds(10));
            // The world is delivered through the streaming connection,
            // so this is the call that really talks to the server.
            candidate.getWorld().close();
            client = candidate;
        } catch (RuntimeException exception) {
            client = null;
        }
        assumeTrue(client != null, "no CARLA server answered on " + HOST + ":" + PORT);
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
    static void disconnectFromTheServer() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    @Test
    void closingAnActorDestroysItOnTheServer() {
        try (var world = client.getWorld()) {
            var before = countActors(world);

            long id;
            try (var vehicle = spawnVehicle(world)) {
                id = vehicle.getId();
                assertTrue(waitUntilAlive(world, id), "the vehicle should be on the server");
            }
            // The block above closed the handle: the vehicle has to be
            // gone from the simulation, not left behind as a ghost.

            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");
            assertEquals(before, countActors(world), "the actor should not be counted anymore");
        }
    }

    @Test
    void destroyingAnActorBeforeClosingItRemovesItFromTheServer() {
        try (var world = client.getWorld()) {
            var before = countActors(world);

            var vehicle = spawnVehicle(world);
            long id = vehicle.getId();
            assertTrue(waitUntilAlive(world, id), "the vehicle should be on the server");

            assertTrue(vehicle.destroy(), "the server should confirm the destruction");
            assertTrue(vehicle.isDestroyed(), "the actor should know it was destroyed");
            vehicle.close();

            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");
            assertEquals(before, countActors(world), "the actor should not be counted anymore");
        }
    }

    @Test
    void destroyingAnAlreadyDestroyedActorFails() {
        try (var world = client.getWorld()) {
            var vehicle = spawnVehicle(world);
            long id = vehicle.getId();
            assertTrue(waitUntilAlive(world, id), "the vehicle should be on the server");

            assertTrue(vehicle.destroy());

            var failure = assertThrows(CarlaException.class, vehicle::destroy);
            assertTrue(failure.getMessage().contains("already destroyed"),
                    "the message should say the actor was already destroyed: " + failure.getMessage());

            // The handle is still usable, and closing it only releases it.
            vehicle.close();
            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");
        }
    }

    @Test
    void destroyingAClosedActorFails() {
        try (var world = client.getWorld()) {
            var vehicle = spawnVehicle(world);
            long id = vehicle.getId();
            assertTrue(waitUntilAlive(world, id), "the vehicle should be on the server");

            // Closing destroys the actor and releases the handle.
            vehicle.close();
            assertTrue(vehicle.isDestroyed(), "closing should have destroyed the actor");
            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");

            // The native pointer is gone, so the server cannot be
            // reached anymore.
            assertThrows(CarlaException.class, vehicle::destroy);
        }
    }

    @Test
    void destroyAndCloseRemovesTheActorAndTheHandle() {
        try (var world = client.getWorld()) {
            var before = countActors(world);

            var vehicle = spawnVehicle(world);
            long id = vehicle.getId();
            assertTrue(waitUntilAlive(world, id), "the vehicle should be on the server");

            vehicle.destroyAndClose();

            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");
            assertEquals(before, countActors(world), "the actor should not be counted anymore");
            assertThrows(CarlaException.class, vehicle::getId, "the handle should be closed");
        }
    }

    @Test
    void aBorrowedActorIsNotDestroyedWhenItsHandleIsClosed() {
        try (var world = client.getWorld()) {
            var vehicle = spawnVehicle(world);
            long id = vehicle.getId();
            assertTrue(waitUntilAlive(world, id), "the vehicle should be on the server");

            // The handle of an actor the caller does not own: closing
            // it releases the memory and leaves the actor alone.
            var borrowed = world.getActor(id);
            assertTrue(borrowed != null);
            borrowed.close();
            assertFalse(borrowed.isDestroyed(), "a borrowed actor must not be destroyed");
            assertTrue(isAlive(world, id), "the actor should still be on the server");

            // Only an explicit destruction removes it.
            assertTrue(vehicle.destroy(), "the server should confirm the destruction");
            vehicle.close();
            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");
        }
    }

    @Test
    void destroyingAnActorOnlyWorksWhenTheServerKnowsIt() {
        try (var world = client.getWorld()) {
            var before = countActors(world);

            var vehicle = spawnVehicle(world);
            long id = vehicle.getId();

            // The state of an actor comes from the last frame the client
            // received, and a fresh actor may not be in it yet: the
            // server then answers that the actor is invalid, refuses
            // the destruction, and the actor stays on the server.
            boolean knownByTheServer = vehicle.isAlive();
            boolean destroyed = vehicle.destroy();

            if (!knownByTheServer) {
                assertFalse(destroyed, "an actor that is not in a frame yet cannot be destroyed");
                assertTrue(isAlive(world, id), "the actor is still on the server");
                assertFalse(vehicle.isDestroyed(), "the destruction was not confirmed");

                assertTrue(waitUntilAlive(world, id), "the vehicle should reach a frame");
                assertTrue(vehicle.destroy(), "now the server confirms the destruction");
            } else {
                assertTrue(destroyed, "the server should confirm the destruction");
            }
            vehicle.close();

            assertTrue(waitUntilGone(world, id), "the actor should be gone from the server");
            assertEquals(before, countActors(world), "the actor should not be counted anymore");
        }
    }

    /**
     * Spawns a vehicle on the first free spawn point of the map.
     */
    private static Vehicle spawnVehicle(World world) {
        try (var blueprints = world.getBlueprintLibrary()) {
            var blueprint = blueprints.find("vehicle.tesla.model3");
            for (var spawnPoint : world.getSpawnPoints()) {
                var vehicle = world.trySpawnVehicle(blueprint, spawnPoint);
                if (vehicle != null) {
                    return vehicle;
                }
            }
        }
        throw new IllegalStateException("no free spawn point on the map");
    }

    /**
     * Counts the actors of the current frame, the list the server sends
     * with every frame.
     */
    private static int countActors(World world) {
        try (var actors = world.getActors()) {
            return actors.size();
        }
    }

    /**
     * Tells whether the actor is part of the list of the current frame.
     * The lookup by id is not used on purpose: the client answers it
     * from a cache that outlives the actor.
     */
    private static boolean isAlive(World world, long id) {
        try (var actors = world.getActors()) {
            return actors.stream().anyMatch(actor -> actor.getId() == id);
        }
    }

    /**
     * Waits for the server to drop the actor from the frames it sends.
     */
    private static boolean waitUntilGone(World world, long id) {
        long deadline = System.currentTimeMillis() + VANISHING_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            if (!isAlive(world, id)) {
                return true;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !isAlive(world, id);
    }

    /**
     * Waits for the server to send a frame that carries the actor.
     *
     * <p>An actor that was just spawned is not in the frames the client
     * received yet, and the state of an actor is read from the last
     * one: until the actor shows up, the server answers that it is
     * invalid, and destroying it is a no-op.</p>
     */
    private static boolean waitUntilAlive(World world, long id) {
        long deadline = System.currentTimeMillis() + VANISHING_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            if (isAlive(world, id)) {
                return true;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return isAlive(world, id);
    }
}
