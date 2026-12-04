package org.carla.javacpp.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * The lifecycle of the thread that listens to a sensor.
 *
 * <p>A sensor that is listened to runs a background thread that polls the
 * server in native code. Closing the sensor frees the native handle, and
 * the thread has to be gone before that: a thread still polling a freed
 * handle is a use after free, and it takes the whole JVM down with an
 * {@code EXCEPTION_ACCESS_VIOLATION}.</p>
 */
final class SensorListenerLifecycleIT {

    @Test
    void closingASensorWithAListenerStopsItsThread() throws InterruptedException {
        try (var client = new Client("localhost", 2000)) {
            client.setTimeout(Duration.ofSeconds(10));
            try (var world = client.getWorld();
                 var blueprints = world.getBlueprintLibrary();
                 var vehicle = world.spawnVehicle(blueprints.filter("vehicle.*").get(0), world.getSpawnPoints().get(0))) {

                var collision = world.spawnCollisionSensor(
                    vehicle,
                    new Transform(new Location(0.0, 0.0, 0.0), new Rotation(0.0, 0.0, 0.0)));
                var threadName = "carla-collision-listener-" + collision.getId();

                collision.listen(event -> {
                    // the callback never fires here: the sensor is closed right away
                });
                assertTrue(awaitThread(threadName), "the listener thread never started");

                // The handle is freed here. Without the wait for the thread,
                // the thread is still inside the native poll of a handle that
                // does not exist anymore.
                collision.close();

                // The thread has to be gone the moment close() returns: it
                // leaves the native poll on its own, but up to 250 ms later.
                assertFalse(isAlive(threadName), "the listener thread is still alive: " + threadName);
                vehicle.destroy();
            }
        }
    }

    /**
     * Tells whether a thread with the given name is alive.
     *
     * @param name the name of the thread.
     * @return {@code true} when the thread is running.
     */
    private static boolean isAlive(String name) {
        return Thread.getAllStackTraces().keySet().stream()
            .anyMatch(thread -> thread.getName().equals(name) && thread.isAlive());
    }

    /**
     * Waits for a thread with the given name to show up.
     *
     * @param name the name of the thread.
     * @return {@code true} when the thread is running.
     */
    private static boolean awaitThread(String name) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (isAlive(name)) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }
}
