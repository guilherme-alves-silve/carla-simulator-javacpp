package org.carla.javacpp.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.carla.javacpp.binding.CarlaNative;

/**
 * Represents the current simulated world on the CARLA server.
 *
 * <p>A {@code World} exposes the high-level objects needed to drive a
 * CARLA simulation: the map, the blueprint library, the actors that
 * are currently alive, the recommended spawn points, and convenience
 * methods to spawn vehicles and sensors. The class is
 * {@link AutoCloseable}; closing it releases the underlying native
 * handle but does not affect the simulation itself.</p>
 *
 * <p>Instances are obtained from {@link Client#getWorld()} and are
 * cheap to create. The same world can be queried concurrently from
 * multiple threads as long as each thread uses its own reference.</p>
 *
 * @see Client
 * @see MapTopology
 * @see Actor
 */
public final class World extends NativeHandle<CarlaNative.WorldHandle> {

    World(CarlaNative.WorldHandle handle) {
        super(handle);
    }

    /**
     * Returns the name of the currently loaded map (for example
     * {@code "Town01"} or {@code "Town10HD_Opt"}).
     *
     * @return the map name as reported by the server.
     * @throws CarlaException if the world is already closed.
     */
    public String getMapName() {
        return handle().GetMapName();
    }

    /**
     * Returns the {@link MapTopology} associated with this world.
     *
     * <p>The map is independent of the world: the returned object can
     * outlive the world it came from and must be closed
     * independently.</p>
     *
     * @return a new {@link MapTopology} handle.
     * @throws CarlaException if the world is already closed.
     */
    public MapTopology getMap() {
        return new MapTopology(handle().GetMap());
    }

    /**
     * Returns the server-side blueprint library, used to enumerate and
     * look up the actor types that can be spawned on this map.
     *
     * @return a new {@link BlueprintLibrary} handle.
     * @throws CarlaException if the world is already closed.
     */
    public BlueprintLibrary getBlueprintLibrary() {
        return new BlueprintLibrary(handle().GetBlueprintLibrary());
    }

    /**
     * Returns every actor currently alive in the world.
     *
     * <p>The returned {@link ActorList} is a snapshot; iterating over
     * it is safe even if the world changes between snapshots, and the
     * list must be closed when no longer needed to release the
     * underlying native memory.</p>
     *
     * @return a new {@link ActorList}.
     * @throws CarlaException if the world is already closed.
     */
    public ActorList getActors() {
        return new ActorList(handle().GetActors());
    }

    /**
     * Returns the recommended spawn points for vehicles on this map.
     *
     * <p>The list is a snapshot of the transforms registered in the
     * current map. Each {@link Transform} is a value object; closing
     * the world does not invalidate them.</p>
     *
     * @return an immutable list of spawn point transforms, possibly
     *         empty for maps without predefined spawn points.
     * @throws CarlaException if the world is already closed.
     */
    public List<Transform> getSpawnPoints() {
        var nativeResult = handle().GetSpawnPoints();
        try {
            var spawnPoints = new ArrayList<Transform>(Math.toIntExact(nativeResult.Size()));
            for (long i = 0; i < nativeResult.Size(); i++) {
                spawnPoints.add(Transform.fromNative(nativeResult.Get(i)));
            }
            return spawnPoints;
        } finally {
            nativeResult.deallocate(false);                      // disarm the JavaCPP deallocator, do not free
            CarlaNative.DeleteTransformListHandle(nativeResult); // performs the single C++ delete
        }
    }

    /**
     * Returns the debug helper of this world.
     *
     * <p>The helper draws shapes and text in the world of the
     * simulator: the drawing happens on the server, so it shows up in
     * the window of the simulator and not in the images of the
     * sensors.</p>
     *
     * <p>The returned helper is independent of the world and must be
     * closed on its own.</p>
     *
     * @return a new {@link DebugHelper} handle.
     * @throws CarlaException if the world is already closed.
     */
    public DebugHelper getDebugHelper() {
        return new DebugHelper(handle().MakeDebugHelper());
    }

    /**
     * Returns the current simulation settings.
     *
     * @return the active {@link WorldSettings} (synchronous mode, no
     *         rendering flag, and fixed delta seconds when enabled).
     * @throws CarlaException if the world is already closed.
     */
    public WorldSettings getSettings() {
        return WorldSettings.fromNative(handle().GetSettings());
    }

    /**
     * Applies new simulation settings using a default 5 second timeout.
     *
     * @param settings new settings to push to the server.
     * @return the id of the settings frame acknowledged by the server.
     * @throws CarlaException if the world is already closed, the
     *                        settings are rejected, or the timeout
     *                        elapses.
     * @see #applySettings(WorldSettings, long)
     */
    public long applySettings(WorldSettings settings) {
        return handle().ApplySettings(settings.toNative(), 5_000);
    }

    /**
     * Applies new simulation settings, blocking until the server
     * acknowledges the change or the timeout elapses.
     *
     * @param settings     new settings to push to the server. Must be
     *                     non-null.
     * @param timeoutMillis maximum time, in milliseconds, to wait for
     *                      the server to acknowledge the new settings.
     * @return the id of the settings frame acknowledged by the server.
     * @throws CarlaException          if the world is already closed,
     *                                  the settings are rejected, or
     *                                  the timeout elapses.
     * @throws IllegalArgumentException if {@code settings} is
     *                                  {@code null} or
     *                                  {@code timeoutMillis <= 0}.
     */
    public long applySettings(WorldSettings settings, long timeoutMillis) {
        return handle().ApplySettings(settings.toNative(), timeoutMillis);
    }

    /**
     * Advances the simulation by a single step using a 5 second
     * timeout.
     *
     * <p>This call is meaningful only when the world is in synchronous
     * mode (see {@link WorldSettings#synchronousMode(boolean)}).
     * Otherwise the server ignores the tick request and the call
     * returns immediately.</p>
     *
     * @return the frame id of the tick acknowledged by the server.
     * @throws CarlaException if the world is already closed.
     */
    public long tick() {
        return tick(5_000);
    }

    /**
     * Advances the simulation by a single step, blocking until the
     * server acknowledges the tick or the timeout elapses.
     *
     * @param timeoutMillis maximum time, in milliseconds, to wait for
     *                      the server to acknowledge the tick.
     * @return the frame id of the tick acknowledged by the server.
     * @throws CarlaException if the world is already closed or the
     *                        timeout elapses.
     */
    public long tick(long timeoutMillis) {
        return handle().Tick(timeoutMillis);
    }

    /**
     * Returns the current weather parameters in effect.
     *
     * @return the active {@link WeatherParameters}.
     * @throws CarlaException if the world is already closed.
     */
    public WeatherParameters getWeather() {
        return WeatherParameters.fromNative(handle().GetWeather());
    }

    /**
     * Replaces the current weather with the given parameters.
     *
     * <p>The change is applied immediately and affects every actor in
     * the simulation.</p>
     *
     * @param weather new weather parameters; must be non-null.
     * @throws CarlaException          if the world is already closed.
     * @throws IllegalArgumentException if {@code weather} is
     *                                  {@code null}.
     */
    public void setWeather(WeatherParameters weather) {
        handle().SetWeather(weather.toNative());
    }

    /**
     * Returns a random location on the pedestrian navigation mesh.
     *
     * <p>The navigation mesh is the set of points where a pedestrian can
     * stand; it is the natural spawn area for walkers.</p>
     *
     * @return a random location, or {@link Optional#empty()} when the
     *         map has no pedestrian navigation mesh.
     * @throws CarlaException if the world is already closed.
     */
    public Optional<Location> getRandomLocationFromNavigation() {
        var value = handle().GetRandomLocationFromNavigation();
        if (!value.found()) {
            return Optional.empty();
        }
        return Optional.of(new Location(value.x(), value.y(), value.z()));
    }

    /**
     * Sets how often the pedestrians are allowed to cross the road.
     *
     * @param percentage probability in {@code [0, 1]}: {@code 0.0}
     *                    means no pedestrian crosses the road and
     *                    {@code 1.0} means every pedestrian crosses
     *                    when it needs to.
     * @throws CarlaException          if the world is already closed.
     * @throws IllegalArgumentException if {@code percentage} is out of
     *                                  the {@code [0, 1]} range.
     */
    public void setPedestriansCrossFactor(float percentage) {
        if (percentage < 0f || percentage > 1f) {
            throw new IllegalArgumentException("percentage must be in [0, 1], got: " + percentage);
        }
        handle().SetPedestriansCrossFactor(percentage);
    }

    /**
     * Seeds the random number generator of the pedestrians module.
     *
     * <p>With the same seed, the same pedestrians are spawned at the
     * same places — the seed makes an experiment reproducible.</p>
     *
     * @param seed the seed.
     * @throws CarlaException if the world is already closed.
     */
    public void setPedestriansSeed(int seed) {
        handle().SetPedestriansSeed(seed);
    }

    /**
     * Spawns an actor in the world from the given blueprint and
     * transform.
     *
     * <p>This call blocks until the server confirms the spawn. It
     * throws if the spawn position is invalid (for example, inside
     * another actor or on an unwalkable surface for a walker); use
     * {@link #trySpawnActor(Blueprint, Transform)} to fall back to
     * {@code null} instead.</p>
     *
     * @param blueprint blueprint that describes the actor type and its
     *                  initial attributes; usually obtained from
     *                  {@link BlueprintLibrary#filter(String)} or
     *                  {@link BlueprintLibrary#find(String)}.
     * @param transform initial world transform (location and rotation).
     * @return a new {@link Actor} bound to the spawned native actor.
     * @throws CarlaException if the world is already closed or the
     *                        spawn fails.
     */
    public Actor spawnActor(Blueprint blueprint, Transform transform) {
        return new Actor(handle().SpawnActor(blueprint.handle(), transform.toNative()));
    }

    /**
     * Spawns an actor with {@code parent} as its parent actor.
     *
     * <p>The parent is the actor the new one follows around. Some
     * blueprints only work when the actor is created with a parent: the
     * walker AI controller ({@code controller.ai.walker}) is the
     * canonical example, because the server refuses to start a
     * controller that is not attached to the walker it drives.</p>
     *
     * @param blueprint blueprint describing the actor type.
     * @param transform initial world transform.
     * @param parent the parent actor; it is not owned by the caller.
     * @return a new {@link Actor} bound to the spawned native actor.
     * @throws CarlaException if the world is already closed or the
     *                        spawn fails.
     */
    public Actor spawnActor(Blueprint blueprint, Transform transform, Actor parent) {
        return new Actor(handle()
            .SpawnActorWithParent(blueprint.handle(), transform.toNative(), parent.handle()));
    }

    /**
     * Attempts to spawn an actor, returning {@code null} instead of
     * throwing when the spawn fails.
     *
     * @param blueprint blueprint describing the actor type.
     * @param transform initial world transform.
     * @return the new {@link Actor}, or {@code null} if the server
     *         rejected the spawn.
     * @throws CarlaException if the world is already closed.
     */
    public Actor trySpawnActor(Blueprint blueprint, Transform transform) {
        var actor = handle().TrySpawnActor(blueprint.handle(), transform.toNative());
        return actor == null || actor.isNull() ? null : new Actor(actor);
    }

    /**
     * Attempts to spawn an actor with {@code parent} as its parent
     * actor, returning {@code null} instead of throwing when the spawn
     * fails.
     *
     * @param blueprint blueprint describing the actor type.
     * @param transform initial world transform.
     * @param parent the parent actor; it is not owned by the caller.
     * @return the new {@link Actor}, or {@code null} if the server
     *         rejected the spawn.
     * @throws CarlaException if the world is already closed.
     */
    public Actor trySpawnActor(Blueprint blueprint, Transform transform, Actor parent) {
        var actor = handle()
            .TrySpawnActorWithParent(blueprint.handle(), transform.toNative(), parent.handle());
        return actor == null || actor.isNull() ? null : new Actor(actor);
    }

    /**
     * Spawns a vehicle from a vehicle blueprint.
     *
     * <p>Functionally equivalent to {@link #spawnActor(Blueprint, Transform)}
     * but returns a more specific {@link Vehicle} so vehicle-only APIs
     * (such as {@link Vehicle#setAutopilot(boolean)}) are available
     * without a cast.</p>
     *
     * @param blueprint vehicle blueprint (for example
     *                  {@code vehicle.tesla.model3}).
     * @param transform initial transform.
     * @return a new {@link Vehicle}.
     * @throws CarlaException if the spawn fails.
     */
    public Vehicle spawnVehicle(Blueprint blueprint, Transform transform) {
        return new Vehicle(handle().SpawnActor(blueprint.handle(), transform.toNative()));
    }

    /**
     * Attempts to spawn a vehicle, returning {@code null} when the
     * server refuses the spawn.
     *
     * @param blueprint vehicle blueprint.
     * @param transform initial transform.
     * @return a new {@link Vehicle}, or {@code null} if the spawn was
     *         rejected.
     * @throws CarlaException if the world is already closed.
     */
    public Vehicle trySpawnVehicle(Blueprint blueprint, Transform transform) {
        var actor = handle().TrySpawnActor(blueprint.handle(), transform.toNative());
        return actor == null || actor.isNull() ? null : new Vehicle(actor);
    }

    /**
     * Spawns a pedestrian (walker) from a walker blueprint.
     *
     * <p>Functionally equivalent to {@link #spawnActor(Blueprint, Transform)}
     * but returns a more specific {@link Walker} so walker-only APIs
     * (such as {@link Walker#applyControl(WalkerControl)}) are available
     * without a cast.</p>
     *
     * @param blueprint walker blueprint (for example
     *                  {@code walker.pedestrian.0001}).
     * @param transform initial transform; the walker must stand on the
     *                  pedestrian navigation mesh.
     * @return a new {@link Walker}.
     * @throws CarlaException if the spawn fails — most often because
     *                        the position is not on the navigation
     *                        mesh.
     */
    public Walker spawnWalker(Blueprint blueprint, Transform transform) {
        return new Walker(handle().SpawnActor(blueprint.handle(), transform.toNative()));
    }

    /**
     * Attempts to spawn a pedestrian, returning {@code null} when the
     * server refuses the spawn.
     *
     * @param blueprint walker blueprint.
     * @param transform initial transform.
     * @return the new {@link Walker}, or {@code null} if the server
     *         rejected the spawn.
     * @throws CarlaException if the world is already closed.
     */
    public Walker trySpawnWalker(Blueprint blueprint, Transform transform) {
        var actor = handle().TrySpawnActor(blueprint.handle(), transform.toNative());
        return actor == null || actor.isNull() ? null : new Walker(actor);
    }

    /**
     * Spawns the AI controller of a pedestrian.
     *
     * <p>The controller is the agent that walks the pedestrian along
     * the sidewalks by itself. The blueprint is the one of the server,
     * {@code controller.ai.walker}, and the controller <em>must</em> be
     * created with the walker it drives as its parent — the server
     * refuses to start a controller that is not attached to a
     * walker:</p>
     *
     * <pre>{@code
     * var blueprint = world.getBlueprintLibrary().find("controller.ai.walker");
     * try (var walker = world.spawnWalker(walkerBlueprint, transform);
     *      var controller = world.spawnWalkerController(blueprint, transform, walker)) {
     *     controller.setMaxSpeed(1.4f);
     *     controller.start();
     *     controller.goToLocation(destination);
     * }
     * }</pre>
     *
     * <p>The controller does nothing until it is started, and it is the
     * controller that moves the walker: the walker itself does not
     * receive any walking command.</p>
     *
     * @param blueprint controller blueprint
     *                  ({@code controller.ai.walker}).
     * @param transform initial transform of the controller.
     * @param parent the walker the controller drives; it is not owned by
     *               the caller.
     * @return a new {@link WalkerController}.
     * @throws CarlaException if the world is already closed or the spawn
     *                        fails.
     */
    public WalkerController spawnWalkerController(Blueprint blueprint, Transform transform, Actor parent) {
        return new WalkerController(handle()
            .SpawnActorWithParent(blueprint.handle(), transform.toNative(), parent.handle()));
    }

    /**
     * Attempts to spawn the AI controller of a pedestrian, returning
     * {@code null} when the server refuses the spawn.
     *
     * @param blueprint controller blueprint
     *                  ({@code controller.ai.walker}).
     * @param transform initial transform of the controller.
     * @param parent the walker the controller drives; it is not owned by
     *               the caller.
     * @return the new {@link WalkerController}, or {@code null} if the
     *         server rejected the spawn.
     * @throws CarlaException if the world is already closed.
     */
    public WalkerController trySpawnWalkerController(Blueprint blueprint, Transform transform, Actor parent) {
        var actor = handle()
            .TrySpawnActorWithParent(blueprint.handle(), transform.toNative(), parent.handle());
        return actor == null || actor.isNull() ? null : new WalkerController(actor);
    }

    /**
     * Returns the spectator actor, the camera of the simulator window.
     *
     * <p>The spectator is a regular actor, registered by the server
     * under the type id {@code spectator}, and it can be moved with
     * {@link Actor#setTransform(Transform)}:</p>
     *
     * <pre>{@code
     * try (var spectator = world.getSpectator()) {
     *     spectator.setTransform(new Transform(location, rotation));
     * }
     * }</pre>
     *
     * <p>Its id is assigned by the server, so do not assume it is
     * {@code 0}: in CARLA 0.9.16 a fresh town gives it the first free
     * id, {@code 1}.</p>
     *
     * @return a new {@link Actor} bound to the spectator.
     * @throws CarlaException if the world is already closed or the server
     *                        has no spectator.
     */
    public Actor getSpectator() {
        var actor = handle().GetSpectator();
        return actor == null || actor.isNull() ? null : new Actor(actor, false);
    }

    /**
     * Returns a single actor of the world by its id.
     *
     * <p><b>The result can be stale.</b> The client keeps a cache of
     * the actors it has already seen, and the lookup answers from that
     * cache before asking the server: an actor that was destroyed
     * after the cache was filled is still returned here, and the
     * {@code null} of the server never arrives. To know what is
     * really alive, use {@link #getActors()}, whose list follows the
     * actors of the current frame, or {@link Actor#isAlive()} on the
     * handle itself.</p>
     *
     * @param id the id of the actor, as returned by
     *           {@link Actor#getId()}.
     * @return a new {@link Actor} bound to the actor, or {@code null}
     *         when the world has no actor with that id.
     * @throws CarlaException if the world is already closed.
     */
    public Actor getActor(long id) {
        var actor = handle().GetActor(id);
        return actor == null || actor.isNull() ? null : new Actor(actor, false);
    }

    /**
     * Spawns an RGB camera sensor attached to the given parent actor.
     *
     * <p>The camera runs on the server and produces BGRA frames that
     * can be polled with {@link Camera#pollImage(long)} or consumed
     * asynchronously via {@link Camera#listen(CameraImageListener)}.</p>
     *
     * @param parent    actor to attach the camera to; usually a
     *                  vehicle. The transform is relative to the
     *                  parent.
     * @param transform local transform of the camera relative to
     *                  {@code parent}.
     * @param width     image width in pixels. Must be positive.
     * @param height    image height in pixels. Must be positive.
     * @param fov       horizontal field of view in degrees. Must be
     *                  strictly between 0 and 180.
     * @return a new {@link Camera}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public Camera spawnRgbCamera(Actor parent, Transform transform, int width, int height, double fov) {
        return new Camera(handle().SpawnRgbCamera(parent.handle(), transform.toNative(), width, height, fov));
    }

    /**
     * Spawns a collision sensor attached to the given parent actor.
     *
     * <p>The sensor fires whenever the parent is involved in a
     * collision. Use {@link CollisionSensor#listen(CollisionEventListener)}
     * for asynchronous notifications or
     * {@link CollisionSensor#pollEvent(long)} for manual polling.</p>
     *
     * @param parent    actor to attach the sensor to.
     * @param transform local transform relative to {@code parent}.
     * @return a new {@link CollisionSensor}.
     * @throws CarlaException if the world is already closed or the
     *                        sensor cannot be created.
     */
    public CollisionSensor spawnCollisionSensor(Actor parent, Transform transform) {
        return new CollisionSensor(handle().SpawnCollisionSensor(parent.handle(), transform.toNative()));
    }

    /**
     * Spawns a LIDAR sensor attached to the given parent actor.
     *
     * @param parent    actor to attach the sensor to.
     * @param transform local transform relative to {@code parent}.
     * @param options   LIDAR configuration; see {@link LidarSensorOptions}
     *                  for defaults.
     * @return a new {@link LidarSensor}.
     * @throws CarlaException if the world is already closed, the
     *                        options are invalid, or the sensor cannot
     *                        be created.
     */
    public LidarSensor spawnLidar(
        Actor parent,
        Transform transform,
        LidarSensorOptions options
    ) {
        return new LidarSensor(handle().SpawnLidar(
            parent.handle(),
            transform.toNative(),
            options.channels(),
            options.range(),
            options.pointsPerSecond(),
            options.rotationFrequency(),
            options.upperFov(),
            options.lowerFov()));
    }

    /**
     * Spawns a camera of any kind attached to the given parent actor.
     *
     * <p>Every camera of CARLA delivers BGRA frames; what changes is
     * the meaning of the bytes of the pixel. The encoding tells which
     * one it is, and the frames are decoded with the methods of
     * {@link CameraImage}: {@link CameraImage#depthMetersAt(int, int)},
     * {@link CameraImage#semanticTagAt(int, int)} and
     * {@link CameraImage#instanceIdAt(int, int)}.</p>
     *
     * @param parent    actor to attach the camera to.
     * @param transform local transform relative to {@code parent}.
     * @param encoding  the kind of camera, which carries the id of the
     *                  blueprint of the server.
     * @param width     image width in pixels. Must be positive.
     * @param height    image height in pixels. Must be positive.
     * @param fov       horizontal field of view in degrees. Must be
     *                  strictly between 0 and 180.
     * @return a new {@link Camera}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public Camera spawnCamera(
        Actor parent,
        Transform transform,
        CameraEncoding encoding,
        int width,
        int height,
        double fov
    ) {
        return new Camera(handle().SpawnCamera(
            parent.handle(),
            transform.toNative(),
            encoding.blueprintId(),
            width,
            height,
            fov));
    }

    /**
     * Spawns an optical flow camera attached to the given parent
     * actor.
     *
     * <p>The camera sends the displacement of every point of the
     * image, not a picture of the scene.</p>
     *
     * @param parent    actor to attach the camera to.
     * @param transform local transform relative to {@code parent}.
     * @param width     image width in pixels. Must be positive.
     * @param height    image height in pixels. Must be positive.
     * @param fov       horizontal field of view in degrees. Must be
     *                  strictly between 0 and 180.
     * @return a new {@link OpticalFlowSensor}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public OpticalFlowSensor spawnOpticalFlowCamera(
        Actor parent,
        Transform transform,
        int width,
        int height,
        double fov
    ) {
        return new OpticalFlowSensor(handle().SpawnOpticalFlowCamera(
            parent.handle(),
            transform.toNative(),
            width,
            height,
            fov));
    }

    /**
     * Spawns a DVS camera attached to the given parent actor.
     *
     * <p>The camera sends a stream of events: one for every change
     * of brightness of a pixel.</p>
     *
     * @param parent              actor to attach the camera to.
     * @param transform           local transform relative to
     *                            {@code parent}.
     * @param width               image width in pixels. Must be
     *                            positive.
     * @param height              image height in pixels. Must be
     *                            positive.
     * @param fov                 horizontal field of view in degrees.
     *                            Must be strictly between 0 and 180.
     * @param positiveThreshold   threshold of the positive events, in
     *                            the logarithmic scale of the
     *                            intensity. Must be positive.
     * @param negativeThreshold   threshold of the negative events, in
     *                            the logarithmic scale of the
     *                            intensity. Must be positive.
     * @return a new {@link DvsSensor}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public DvsSensor spawnDvsCamera(
        Actor parent,
        Transform transform,
        int width,
        int height,
        double fov,
        float positiveThreshold,
        float negativeThreshold
    ) {
        return new DvsSensor(handle().SpawnDvsCamera(
            parent.handle(),
            transform.toNative(),
            width,
            height,
            fov,
            positiveThreshold,
            negativeThreshold));
    }

    /**
     * Spawns a RADAR sensor attached to the given parent actor.
     *
     * <p>The radar sweeps a cone around itself and reports the
     * objects it finds, with their distance, their direction and
     * their radial speed.</p>
     *
     * @param parent           actor to attach the sensor to.
     * @param transform        local transform relative to
     *                         {@code parent}.
     * @param horizontalFov    horizontal field of view, in degrees.
     *                         Must be positive.
     * @param verticalFov      vertical field of view, in degrees.
     *                         Must be positive.
     * @param range            how far the radar reaches, in meters.
     *                         Must be positive.
     * @param pointsPerSecond  how many points the radar sends per
     *                         second. Must be positive.
     * @return a new {@link RadarSensor}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public RadarSensor spawnRadar(
        Actor parent,
        Transform transform,
        double horizontalFov,
        double verticalFov,
        double range,
        int pointsPerSecond
    ) {
        return new RadarSensor(handle().SpawnRadar(
            parent.handle(),
            transform.toNative(),
            horizontalFov,
            verticalFov,
            range,
            pointsPerSecond));
    }

    /**
     * Spawns a GNSS sensor attached to the given parent actor.
     *
     * <p>The sensor sends one measurement per tick, with the
     * position of the parent on the Earth.</p>
     *
     * @param parent    actor to attach the sensor to.
     * @param transform local transform relative to {@code parent}.
     * @return a new {@link GnssSensor}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public GnssSensor spawnGnss(Actor parent, Transform transform) {
        return new GnssSensor(handle().SpawnGnss(parent.handle(), transform.toNative()));
    }

    /**
     * Spawns a lane invasion sensor attached to the given parent
     * actor.
     *
     * <p>The sensor fires when the vehicle crosses a lane marking.
     * The crossing is computed by the client, so the sensor only
     * works attached to a vehicle.</p>
     *
     * @param parent    actor to attach the sensor to; it must be a
     *                  vehicle.
     * @param transform local transform relative to {@code parent}.
     * @return a new {@link LaneInvasionSensor}.
     * @throws CarlaException if the world is already closed, the
     *                        parent is invalid, or the sensor cannot
     *                        be created.
     */
    public LaneInvasionSensor spawnLaneInvasionSensor(Actor parent, Transform transform) {
        return new LaneInvasionSensor(handle().SpawnLaneInvasionSensor(parent.handle(), transform.toNative()));
    }

    /**
     * Releases the underlying native world handle.
     *
     * <p>Called automatically by {@link #close()}; user code should not
     * invoke this method directly.</p>
     *
     * @param handle the native handle to release. Must be non-null.
     */
    @Override
    protected void release(CarlaNative.WorldHandle handle) {
        handle.deallocate(false);              // disarm the JavaCPP deallocator, do not free
        CarlaNative.DeleteWorldHandle(handle); // performs the single C++ delete
    }
}
