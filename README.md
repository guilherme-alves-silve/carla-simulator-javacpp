# CARLA Simulator JavaCPP

Java bindings for the [CARLA Simulator](https://carla.org/) using [JavaCPP](https://github.com/bytedeco/javacpp).

This project provides Java access to the CARLA C++ client API, allowing Java applications to interact with CARLA without requiring a separate Python client.

CARLA Simulator Running in Java:

![CARLA Simulator Running in Java](docs/carla_simulator_demo_java.gif)

Route planning with the 0.3.0 API: `MapTopology.getTopology()` returns the road
network in a single round trip and `GlobalRoutePlanner.traceRoute()` plans a
route on it. The animation below is the live simulator — the vehicle drives
the route the planner returned, the panel on the right shows the values of
the API while it happens:

![Route planning with GlobalRoutePlanner](docs/carla-route-planning.gif)

The same run in 3D — the vehicle following the route the planner
returned inside the simulator — and the lateral offset animation of the
navigation API:

- [Route planning in 3D (MP4)](docs/carla-route-planning-3d.mp4)
- [Lateral offset, right turn (MP4)](docs/carla-lateral-offset-right-circle-640.mp4)
- [Lateral offset, left turn (MP4)](docs/carla-lateral-offset-left-circle-640.mp4)

## Features

- Java bindings for the CARLA C++ client API
- Native integration through JavaCPP
- Maven Central distribution
- Native artifacts for Linux and Windows
- Support for CARLA client functionality directly from Java
- Suitable for reinforcement learning, robotics, autonomous driving, simulation and research applications

## Related Projects

[CARLA Simulator](https://carla.org/)
[CARLA GitHub Repository](https://github.com/carla-simulator/carla)
[JavaCPP](https://github.com/bytedeco/javacpp)

## Requirements

### Runtime

To use the published library, you need:

- Java 17 or later
- [CARLA Simulator 0.9.16](https://github.com/carla-simulator/carla/releases#release-0.9.16)
  - Probably you need to install [DirectX](https://www.microsoft.com/en-us/download/details.aspx?id=35)
- Maven 3.8 or later

The CARLA Simulator itself must be running before connecting to it from Java.

# Installation

The library is published to Maven Central.

## Maven

Add the Java artifact to your Maven project:

```xml
<dependency>
    <groupId>io.github.guilherme-alves-silve</groupId>
    <artifactId>carla-simulator-javacpp</artifactId>
    <version>VERSION</version>
</dependency>
```

### Linux

```xml
<dependency>
    <groupId>io.github.guilherme-alves-silve</groupId>
    <artifactId>carla-simulator-javacpp</artifactId>
    <version>VERSION</version>
    <classifier>linux-x86_64</classifier>
</dependency>
```

### Windows

```xml
<dependency>
    <groupId>io.github.guilherme-alves-silve</groupId>
    <artifactId>carla-simulator-javacpp</artifactId>
    <version>VERSION</version>
    <classifier>windows-x86_64</classifier>
</dependency>
```

The platform-specific dependency must match the operating system where the application is running.

The Linux native library is built on Ubuntu 22.04 and needs **glibc 2.34
or later** (the version of Ubuntu 22.04 itself). It links the client,
the rpc, the Recast and the Detour libraries statically, so the only
shared objects it needs at runtime are `libc`, `libm`, `libgcc_s` and
`libstdc++`.

Published artifacts are available on Maven Central:

[https://repo1.maven.org/maven2/io/github/guilherme-alves-silve/carla-simulator-javacpp/](https://repo1.maven.org/maven2/io/github/guilherme-alves-silve/carla-simulator-javacpp/)

### CARLA Simulator

The library acts as a Java interface to the CARLA C++ client. It does not include the CARLA Simulator itself.

You must install and run CARLA separately.

A typical setup consists of:

```text
+-----------------------+
|     Java Application  |
|                       |
|  CARLA JavaCPP API    |
+-----------+-----------+
            |
            | Native calls
            v
+-----------------------+
|    CARLA C++ Client   |
+-----------+-----------+
            |
            | TCP
            v
+-----------------------+
|    CARLA Simulator    |
|                       |
|   localhost:PORT      |
+-----------------------+
```
The default CARLA server port is `2000`.

### Reinforcement Learning

One of the primary use cases for this project is integrating CARLA with Java-based reinforcement learning implementations.

For example:

```text
+----------------------+
| Java RL Algorithm    |
|                      |
| DQN / Rainbow / PPO  |
+----------+-----------+
           |
           v
+----------------------+
| CARLA JavaCPP        |
|                      |
| Java -> Native       |
+----------+-----------+
           |
           v
+----------------------+
| CARLA Simulator      |
|                      |
| Environment          |
+----------------------+
```

### Build from source

Building the native bindings from source additionally requires:

- C++ compiler
- CMake
- JavaCPP
- CARLA C++ client libraries
- CARLA headers
- Platform-specific build tools

See [Building from Source](#building-from-source) for more information.

---

## Observations:

Small Java integration layer for CARLA using JavaCPP and the CARLA C++ client SDK.

The supported path is intentionally small:

```text
Java API -> JavaCPP JNI -> small C++ bridge -> CARLA C++ client SDK -> CARLA simulator
```

JavaCPP is used to generate and compile the JNI glue for `CarlaNative`. This project does not currently generate Java classes from the full CARLA SDK headers with the JavaCPP Parser.

## Current API

Implemented surface:

### Connection and world

- `Client(host, port)`
- `Client.setTimeout(Duration)`
- `Client.getWorld()`
- `Client.getAvailableMaps()` / `Client.getServerVersion()` / `Client.getClientVersion()`
- `World.getMapName()`
- `World.getMap()`
- `World.getBlueprintLibrary()`
- `World.getActors()`
- `World.getActor(id)`
- `World.getSpectator()`
- `World.getSpawnPoints()`
- `World.getSettings()` / `World.applySettings(...)` / `World.tick()`
- `World.getWeather()` / `World.setWeather(...)`
- `World.spawnActor(...)` / `World.trySpawnActor(...)`
- `World.spawnActor(..., parent)` / `World.trySpawnActor(..., parent)`
- `World.spawnVehicle(...)` / `World.trySpawnVehicle(...)`
- `World.spawnWalker(...)` / `World.trySpawnWalker(...)`
- `World.spawnWalkerController(..., parent)` / `World.trySpawnWalkerController(..., parent)`
- `World.spawnRgbCamera(...)`
- `World.spawnCollisionSensor(...)`
- `World.spawnLidar(...)`
- `World.getRandomLocationFromNavigation()`
- `World.setPedestriansCrossFactor(float)` / `World.setPedestriansSeed(int)`
- `World.getDebugHelper()` — draws shapes and text in the world of the simulator
- `DebugHelper.drawPoint(...)` / `DebugHelper.drawLine(...)` / `DebugHelper.drawArrow(...)` / `DebugHelper.drawString(...)`
- `DebugHelper.clearDebugShapes()` / `DebugHelper.clearDebugStrings()`
- `BlueprintLibrary.filter(pattern)` / `BlueprintLibrary.find(id)`
- `Blueprint.setAttribute(key, value)`
- `Actor.getId()` / `Actor.getTypeId()` / `Actor.getTransform()` / `Actor.getLocation()` / `Actor.destroy()`
- `Actor.setTransform(...)` / `Actor.setLocation(...)`
- `Actor.getParent()`
- `Actor.getVelocity()` / `Actor.getAngularVelocity()` / `Actor.getAcceleration()`
- `Actor.setSimulatePhysics(boolean)` / `Actor.isAlive()` / `Actor.isDormant()` / `Actor.isActive()`
- `Vehicle.applyControl(VehicleControl)` / `Vehicle.setAutopilot(boolean)`
- `Walker.applyControl(WalkerControl)` / `Walker.getWalkerControl()`
- `WalkerControl.forward(speed)` / `WalkerControl.forwardJumping(speed)` / `WalkerControl.left(speed)` / `WalkerControl.right(speed)` / `WalkerControl.backward(speed)` / `WalkerControl.of(direction, speed)`
- `WalkerController.start()` / `WalkerController.stop()` / `WalkerController.goToLocation(...)` / `WalkerController.setMaxSpeed(...)` / `WalkerController.getWalker()`
- `Camera.listen(...)` / `Camera.pollImage(...)`
- `CollisionSensor.listen(...)` / `CollisionSensor.pollEvent(...)`
- `LidarSensor.listen(...)` / `LidarSensor.pollMeasurement(...)`

The complete list of what is still missing, against the Python client of
CARLA 0.9.16, is in [docs/API-GAPS.md](docs/API-GAPS.md).

### MapTopology, topology and waypoints

- `MapTopology.getName()`
- `MapTopology.getWaypoint(Location)` / `MapTopology.getWaypoint(Location, projectToRoad)`
- `MapTopology.generateWaypoints(distance)`
- `MapTopology.getTopology()` — the whole road network in one round trip
- `Topology.segments()` / `Topology.size()`
- `Waypoint.getId()` / `Waypoint.getRoadId()` / `Waypoint.getSectionId()` / `Waypoint.getLaneId()` / `Waypoint.getDistance()`
- `Waypoint.getTransform()` / `Waypoint.isJunction()` / `Waypoint.getLaneWidth()`
- `Waypoint.next(distance)` / `Waypoint.previous(distance)`
- `Waypoint.getRight()` / `Waypoint.getLeft()`

### Route planning

- `new GlobalRoutePlanner(map)` / `new GlobalRoutePlanner(map, samplingResolution)`
- `GlobalRoutePlanner.traceRoute(origin, destination)` — the planned route, one
  entry per step, with the maneuver of each step
- `GlobalRoutePlanner.RouteEntry(waypoint, roadOption)`
- `GlobalRoutePlanner.RoadOption` — `VOID`, `LEFT`, `RIGHT`, `STRAIGHT`,
  `LANEFOLLOW`, `CHANGELANELEFT`, `CHANGELANERIGHT`
- `GlobalRoutePlanner.getSamplingResolution()`
- `RouteSearcher.aStar(...)` / `RouteSearcher.dijkstra(...)` — the generic
  search used by the planner, returning a `SearchResult<N>(path, totalCost)`

```java
try (var client = new Client("localhost", 2000)) {
    client.setTimeout(Duration.ofSeconds(10));

    try (var world = client.getWorld();
         var map = world.getMap()) {

        // the road network of the map, one round trip to the server
        try (var topology = map.getTopology()) {
            System.out.println(topology.size() + " road segments");
        }

        // a route from one location to another
        try (var planner = new GlobalRoutePlanner(map, 2.0)) {
            var route = planner.traceRoute(
                    new Location(-93.98, 112.38, 0.0),
                    new Location(70.00, -64.16, 0.0));

            for (var entry : route) {
                System.out.println(entry.roadOption() + " "
                        + entry.waypoint().getTransform().location());
            }
        }
    }
}
```

## Example

```java
try (var client = new Client("localhost", 2000)) {
    client.setTimeout(Duration.ofSeconds(10));

    try (var world = client.getWorld();
         var blueprints = world.getBlueprintLibrary()) {
        List<Blueprint> vehicles = blueprints.filter("vehicle.*");
        var blueprint = vehicles.get(0)
            .setAttribute("role_name", "hero");

        List<Transform> spawnPoints = world.getSpawnPoints();
        var spawnPoint = spawnPoints.get(0);

        // Closing the vehicle destroys it on the server and releases
        // the native handle: the simulation stays clean.
        try (var vehicle = world.spawnVehicle(blueprint, spawnPoint)) {
            var control = new VehicleControl().throttle(0.5f);
            vehicle.applyControl(control);
        }
    }
}
```

## Gotchas

Nine behaviours of the bridge are worth knowing before writing code
against it — all of them were found while recording the animations
above and running the container tests:

- **Closing an actor destroys it.** `close()` removes the actor from the
  simulation before it releases the Java-side handle, so a
  try-with-resources block leaves the simulation clean. The
  destruction happens once: destroying an actor that was already
  destroyed raises `CarlaException`, and closing it again only
  releases the handle. An actor the caller does not own — one that
  comes from `world.getActor(id)`, `world.getSpectator()` or
  `world.getActors()` — is only released, never destroyed.

- **The listener of a sensor has to be gone before the handle is
  freed.** A sensor that is listened to runs a thread of its own, and
  that thread is blocked inside the native poll when the sensor is
  closed. An interrupt does not wake a thread that waits in native
  code, so freeing the handle in the meantime is a use after free: it
  takes the whole JVM down with an `EXCEPTION_ACCESS_VIOLATION` inside
  the `PollEvent` of the native library. `stop()` waits for the thread
  before it returns, and `close()` calls it before it frees the
  handle — measured: the close took the 262 ms of the poll, and the
  thread was gone the moment it returned.

- **A C++ exception of the CARLA client takes the JVM down.** The bridge
  does not translate the exceptions of the C++ client: one that crosses
  the JNI boundary terminates the JVM with the exit code `0xc0000409`,
  and Java cannot catch it. The case that shows up in real use is the
  destroy of a vehicle that the traffic manager drives — the client
  asks the server for the state of an actor the server has already
  given away, and the answer throws. Turn the autopilot off before the
  destroy (`vehicle.setAutopilot(false)`) and the traffic manager lets
  the vehicle go: the destroy of every vehicle of a traffic of a
  hundred then works without a hiccup. The other case is
  `client.getWorld()` against a server that is not ready yet.

- **The AI controller of a walker leaves with the walker.** While it
  drives the walker, the controller lives in a registry of its own on
  the server: `destroy()` on it answers "not found", and the server
  logs `failed to destroy actor ... : unable to destroy actor: not
  found`. Destroy the walker and let the controller go with it; after
  `stop()`, the controller can be destroyed on its own.

- **The state of an actor is read from the last frame the client
  received.** A vehicle that was just spawned is not part of that frame
  yet, so `vehicle.getTransform()` returns the origin
  (`0, 0, 0`) right after the spawn. Wait for the next frame (a few
  tens of milliseconds, or one `world.tick()` in synchronous mode)
  before reading it.

- **`CameraImage.toBufferedImage()` returns an image with an alpha
  channel.** The JPEG writer of the JDK does not support ARGB and
  `ImageIO.write(image, "jpg", file)` fails *silently*, returning
  `false` without writing anything. Write PNG, or flatten the image to
  `TYPE_INT_RGB` first.

- **`traceRoute()` starts at the closest node of the topology**, which
  can be a few meters *behind* the origin you asked for — the planner
  projects the origin onto the road network and works from there. The
  first leg of the route is not necessarily the direction the origin
  was facing.

- **The client always looks for the streaming server on the port 2001
  of the host**, whatever the port of the RPC is, and the second client
  on the port 2002. The world is delivered through that streaming
  connection: if it is not reachable, `client.getWorld()` times out
  even though the RPC answers. A container has to publish those two
  ports on the same numbers of the host — which is what the container
  tests do.

- **The walker AI controller needs the walker as its parent.** It is
  created with `world.spawnWalkerController(blueprint, transform,
  walker)`; a controller without a parent is created all the same, but
  the server refuses to start it (`not attached to walker`).

- **The speed and the target of the controller come after `start()`.**
  The walker joins the navigation mesh when the controller starts, so
  `setMaxSpeed()` and `goToLocation()` before `start()` are silently
  ignored by the server.

- **The synchronous mode freezes the simulator.** In synchronous mode the
  server only advances the simulation when a client ticks it: measured on
  a CARLA 0.9.16 server, the simulation advanced 1192 frames on its own in
  four seconds in asynchronous mode, and **zero** in synchronous mode. A
  world left in synchronous mode looks hung — the window of the simulator
  stops moving — and it stays that way until a client ticks it or the mode
  goes back to asynchronous. A kernel that is interrupted or killed never
  runs its shutdown hook, so the notebooks put the world back into
  asynchronous mode when they start, and they only enable the synchronous
  mode in the cells that tick. The fixed delta goes to null with the mode
  — `world.applySettings(world.getSettings().synchronousMode(false).fixedDeltaSeconds(null))` —
  so the server applies the change without waiting for a frame. With the
  delta still set, the C++ client ticks the world up to thirty times
  waiting for the server to apply it, and every one of those ticks waits
  for the timeout of the client.

## Prerequisites to build from source

- JDK 17+ (the Linux script prefers a JDK 17 in `~/.jdks`, the Windows one takes `JAVA_HOME` or the newest JDK of `~/.jdks`; the bytecode is Java 17 either way, see below)
- Maven 3.9+
- Visual Studio Build Tools x64 on Windows
- local `carla-sdk` with `include/` and `lib/`
- CARLA simulator running separately

### The bytecode is Java 17, whatever the JDK builds it

The POM pins `<maven.compiler.release>17</maven.compiler.release>`,
so the compiler emits Java 17 class files (major version 61) and
refuses any API newer than Java 17, whatever the version of the JDK
that runs the build. Building with a JDK 25 and publishing it is the
same as building with a JDK 17: the consumers run on Java 17 or later.

The native library does not depend on the Java version either: it is
compiled by the C++ compiler of the platform, and the JNI ABI it uses
is the stable one of Java 8.

JavaCPP is pinned to `1.5.10` in `pom.xml`.

`MapTopology` and `Waypoint` are wrappers over the original CARLA C++ client API (`carla::client::Map` and `carla::client::Waypoint`). They are exposed so Java route planning code can stay close to the Python API instead of reimplementing map access from scratch.

Do not commit `carla-sdk/`, `CARLA_*/`, `target/`, `tools/`, JARs, or DLLs.

The local CARLA C++ SDK used here was made possible with help from this Windows build tutorial: [Building CARLA from Source on Windows 10/11 with Visual Studio 2022](https://wambitz.github.io/tech-blog/carla/python/c%2B%2B/simulation/autonomous-vehicles/2024/09/29/carla-win11.html).

The workflow used for this project was not based on copying only a prebuilt SDK from the tutorial. A full CARLA source repository was cloned locally, and only the LibCarla/C++ client SDK pieces needed by this JavaCPP integration were compiled and extracted.

The `carla-sdk/` folder was assembled from the compiled CARLA source tree by copying `LibCarla\source`, CARLA dependency includes, `.lib` files, and DLLs into `include/`, `lib/`, and `bin/`. A small `test_carla.cpp` program was compiled with `cl` first to verify that `carla::client::Client` could connect to the simulator before wiring JavaCPP. The exact script and command are recorded in [docs/WORKFLOW.md](docs/WORKFLOW.md).

## Build the C++ Client SDK on Linux

C++ client SDK build for CARLA 0.9.16, targeting this bridge
(`CarlaBridge.h`/`.cpp`). This section only applies on Linux;
on Windows the SDK is pre-assembled (see the tutorial linked in
the previous section). The build below produces only the client
library and headers needed by the JavaCPP-based Java bindings —
not the PythonAPI and not the simulator server.

### OS requirement

**Ubuntu 22.04.** Do not use a newer release (24.04/26.04
confirmed broken).

The bundled UE4 toolchain
(`v17_clang-10.0.1-centos7`, ~2019/2020) ships its own linker,
which does not understand the RELR compressed relocation format
(`.relr.dyn`) used by glibc on newer Ubuntu releases. This
surfaces as:

```
ld: /usr/lib/x86_64-linux-gnu/libc.so.6: unknown type [0x13] section `.relr.dyn'
ld: skipping incompatible /usr/lib/x86_64-linux-gnu/libc.so.6
```

There is no in-place fix — the toolchain is frozen for UE4.26
ABI compatibility and can't be updated. Use a dedicated Ubuntu
22.04 WSL instance:

```powershell
wsl --install -d Ubuntu-22.04
```

### Prerequisites

1. **GitHub account linked to the Epic Games organization** —
   the `CarlaUnreal/UnrealEngine` fork is private. Link at
   [epicgames.com/account/connections](https://epicgames.com/account/connections),
   accept the org invite emailed to your GitHub account's
   address, then confirm access by opening
   <https://github.com/EpicGames/UnrealEngine> in a browser
   (should not 404).

2. **GitHub Personal Access Token** — HTTPS password auth is
   deprecated; the UE4 clone needs a PAT with `repo` scope
   ([github.com/settings/tokens](https://github.com/settings/tokens)).

3. **System packages:**
   ```bash
   sudo apt-get update
   sudo apt-get install build-essential g++ clang cmake ninja-build \
     libvulkan1 python3 python3-dev python3-pip python3-venv autoconf \
     wget curl rsync unzip git git-lfs libpng-dev libtiff5-dev \
     libjpeg-dev dos2unix
   ```

4. **~130 GB free disk** (91 GB UE4 + ~31 GB CARLA content).

### Steps

The full sequence is automated in
[`scripts/build-libcarla.sh`](scripts/build-libcarla.sh). Manual
equivalent, for reference:

```bash
# 1. Unreal Engine 4.26 fork — provides the ABI-compatible clang toolchain
git clone --depth 1 -b carla https://github.com/CarlaUnreal/UnrealEngine.git ~/UnrealEngine_4.26
cd ~/UnrealEngine_4.26
./Setup.sh && ./GenerateProjectFiles.sh   # no -j: known to break the build
export UE4_ROOT=~/UnrealEngine_4.26

# 2. CARLA repository
git clone -b ue4-dev https://github.com/carla-simulator/carla
export CARLA_UE4_ROOT=/path/to/carla
cd $CARLA_UE4_ROOT
./Update.sh                                        # pulls content/assets

# 3. Dependencies + LibCarla client
UE4_CLANG_BIN=$UE4_ROOT/Engine/Extras/ThirdPartyNotUE/SDKs/HostLinux/Linux_x64/v17_clang-10.0.1-centos7/x86_64-unknown-linux-gnu/bin
export UE4_CLANG=$UE4_CLANG_BIN/clang++
export PATH="$UE4_CLANG_BIN:$PATH"
make setup

# IMPORTANT: re-check the toolchain path after `make setup` — the SDK
# version directory can change/only appear at this point. Re-export
# UE4_CLANG and PATH with the actual path before continuing if it did.
make LibCarla

# 4. Smoke test
clang++ smoke_test.cpp \
    -std=c++14 \
    -I"$HOME/carla/LibCarla/source" \
    -I"$HOME/carla/Build/boost-1.90.0-c10-install/include" \
    -L"$HOME/carla/Build/libcarla-client-build.release/LibCarla/cmake/client" \
    -l:libcarla_client.a \
    -pthread \
    -o smoke_test
```

### Common failure points (already handled by the script)

| Symptom | Cause | Fix |
|---|---|---|
| `bad interpreter: No such file or directory` / stray `$'\r'` in scripts | CRLF line endings from a Windows-side transfer | `find . -name "*.sh" -exec dos2unix {} \;` |
| `Permission denied` running a `.sh` | Executable bit lost during `tar`/transfer | `find . -name "*.sh" -exec chmod +x {} \;` |
| `clang++: not found` | clang not installed | `sudo apt-get install clang` |
| `toolset clang-linux initialization: version '10.0' requested but 'clang++-10.0' not found` | `Util/BuildTools/Setup.sh` hardcodes `BOOST_TOOLSET="clang-10.0"` | Only relevant if bypassing `UE4_CLANG`; the script above avoids this by always pointing at the bundled toolchain. |
| `pyconfig.h file not found` | Boost's python component needs Python dev headers | `sudo apt-get install python3-dev` |
| `CMAKE_MAKE_PROGRAM is not set` (Ninja) | `ninja-build` not installed | `sudo apt-get install ninja-build` |
| `CMAKE_C_COMPILER not set` / path starts with `/Engine/...` | `$UE4_ROOT` unset or wrong in current shell | `export UE4_ROOT=~/UnrealEngine_4.26`; persist in `~/.bashrc` with the **absolute** path, not `~` |
| Toolchain not found even with `UE4_ROOT` correct | `PATH` only has `CC`/`CXX` pointed at the toolchain, but `cmake`/other tools resolve `clang`/`ld`/`ar` via `PATH` directly | Add the toolchain's `bin/` dir to `PATH`, not just `CC`/`CXX`: `export PATH="$UE4_ROOT/Engine/Extras/.../bin:$PATH"`. Re-check this **again after `make setup`** — the SDK version directory can change or only get created at that point. |
| `cp: cannot stat '.../CarlaDependencies/include/.'` | `CARLA_SOURCE` points at a CARLA tree where `make setup` never ran, so the CARLA dependencies package (boost, Eigen, rpclib, Recast) was never downloaded there | Point `CARLA_SOURCE` at the tree used by `scripts/build-libcarla.sh` (`~/carla-simulator/carla-source-full-0.9.16`). The script now warns instead of failing, and then names the header that is missing. |

### Output locations

- Headers: `$CARLA_UE4_ROOT/LibCarla/source/`
- Static lib: `libcarla_client.a` under
  `$CARLA_UE4_ROOT/Build/libcarla-client-build.*/LibCarla/cmake/client/`
  (exact path varies by build config — the script locates it via
  `find`)
- Boost headers used by LibCarla's public API:
  `$CARLA_UE4_ROOT/Build/boost-*-install/include/`

These three paths are the inputs for assembling `carla-sdk/` for
this project (see `assemble-carla-sdk-linux.sh` and
[docs/WORKFLOW.md](docs/WORKFLOW.md) in this repo).

## Build

The native platform classifier (`carla.native.platform`) is
detected at build time by the
[`os-maven-plugin`](https://github.com/trustin/os-maven-plugin)
extension and exposed as `${os.detected.classifier}` (for example
`windows-x86_64` or `linux-x86_64`). It is consumed by the
`maven-jar-plugin` for the platform-specific classifier and by the
JavaCPP `maven-compiler-plugin` to select the matching
`@Platform` entry on `CarlaNative`. To force a specific
classifier (for instance, when cross-building), pass
`-Dcarla.native.platform=linux-x86_64` on the command line.

### One script per operating system

Both scripts do the same thing: they set up the toolchain, run
`mvn -Pnative clean package` and **publish the resulting JARs into
`jars/`**. There is no manual copy step between the build and the
commit — the classifier is derived from the host OS, so a Linux build
can never be published as a Windows artifact.

Windows (Visual Studio Build Tools required):

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build-javacpp.ps1
```

Linux (Ubuntu 22.04, with the CARLA client SDK assembled in
`carla-sdk/`):

```bash
bash scripts/build-javacpp.sh
```

The Linux script assembles the SDK from the CARLA source tree, so
`CARLA_SOURCE` has to point at a tree where `make setup` **and**
`make LibCarla` already ran: that is where the CARLA dependencies
package lands, with the third party headers (boost, Eigen, rpclib,
Recast), and where the client and the rpc libraries are built. A tree
that never ran them has no
`Unreal/CarlaUE4/Plugins/Carla/CarlaDependencies` and no
`libcarla_client.a`, and the script stops with the name of the missing
header or library. The tree built by
[`scripts/build-libcarla.sh`](scripts/build-libcarla.sh) is the right
one:

```bash
export CARLA_SOURCE=~/carla-simulator/carla-source-full-0.9.16
export CARLA_SDK=~/carla-sdk
bash scripts/build-javacpp.sh
```

The headers can also be reused from an SDK that is already assembled
(`ASSEMBLE_SDK=0`), as long as it has the boost and the Eigen headers
and the Linux client libraries.

Both accept the same options in their own idiom; the useful ones are:

| Option | Meaning |
|---|---|
| `-SdkDir` / `CARLA_SDK` | where the CARLA SDK lives (default `J:\carla-sdk` / `$HOME/carla-sdk`) |
| `-JavaHome` / `JAVA_HOME` | the JDK used for the build (auto-detected when not set) |
| `-Maven` / `mvn` | the Maven executable |
| `-SkipTests` | skip the unit tests (the default of the release flow) |
| `-NoPublish` / `ASSEMBLE_SDK=0` | build without touching `jars/` / without rebuilding the SDK |

The version is always read from the `pom.xml`, never hardcoded, so the
published JARs cannot drift from the sources.

### Releasing to Maven Central

The native artifacts have to be built once per operating system, and
the two builds land in the same `jars/` directory. The commit is the
only thing that travels between the machines:

```text
Windows: scripts/build-javacpp.ps1  ->  jars/*-windows-x86_64.jar  ->  git commit + push
Linux:   scripts/build-javacpp.sh    ->  jars/*-linux-x86_64.jar    ->  git commit + push
Either:  scripts/build-centralbundle.sh -> target/central-bundle-VERSION.zip
```

`scripts/build-centralbundle.sh` collects the JARs, the POM, the GPG
signatures and the checksums into the bundle layout that
[Central](https://central.sonatype.com/) expects, and fails when an
artifact is missing — so a bundle can never be produced with only one
platform in it.

Output of the build (the classifier suffix is the value of
`${os.detected.classifier}` for the host that ran the build):

```text
target/carla-simulator-javacpp-VERSION.jar
target/carla-simulator-javacpp-VERSION-{windows,linux}-x86_64.jar
target/carla-simulator-javacpp-VERSION-sources.jar
target/carla-simulator-javacpp-VERSION-javadoc.jar
```

The last two jars are produced automatically by the build
(`maven-source-plugin` and `maven-javadoc-plugin`, both bound to the
`package` phase). The sources jar contains only the
`org.carla.javacpp.api` sources (the JavaCPP-generated binding
and the bundled examples are excluded), and the javadoc jar
contains the browsable HTML documentation for the same surface.

## Install In Local Maven

```powershell
.\scripts\install-local-artifacts.ps1
```

Run this after every API or native bridge change before testing from another Maven project.

## Run Examples

```powershell
.\scripts\start-carla.ps1 -QualityLevel Low
```

Then run from your IDE or compile/run:

```text
src/main/java/org/carla/javacpp/examples/java/CarlaJavaSmokeTest.java
src/main/java/org/carla/javacpp/examples/java/CarlaCameraViewer.java
src/main/java/org/carla/javacpp/examples/java/CarlaTutorialExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaSensorSynchronizationExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaLidarViewer.java
src/main/java/org/carla/javacpp/examples/java/CarlaMultiSensorViewer.java
src/main/java/org/carla/javacpp/examples/java/CarlaWeatherExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaTrafficExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaStartRecordingExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaReplayRecordingExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaRecorderFileInfoExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaRecorderCollisionsExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaRecorderActorsBlockedExample.java
src/main/java/org/carla/javacpp/examples/java/CarlaLateralOffsetAnimation.java
src/main/java/org/carla/javacpp/examples/java/CarlaRoutePlanningAnimation.java
```

`CarlaCameraViewer` is the manual driving example with an RGB camera attached behind the vehicle.

`CarlaLateralOffsetAnimation` and `CarlaRoutePlanningAnimation` are the
examples the animations of this README come from: they drive a vehicle in
the live simulator and write the frames of the route planning
(`GlobalRoutePlanner`, `MapTopology.getTopology()`) and of the lateral offset
(`GlobalRoutePlanner.lateralOffset`).

The corresponding original Python examples copied from CARLA are under:

```text
src/main/java/org/carla/javacpp/examples/python/original
```

Each Java example points to the Python file it was based on, and each copied Python file points back to the Java alternative.

The examples live under `src/main/java/org/carla/javacpp/examples`, next to the API they use; they are excluded from the sources JAR published to Maven Central.

The copied CARLA examples are MIT-licensed. Keep their original copyright headers and see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the original source link and license text.

## Notebooks

The [notebooks](notebooks/README.md) are the executable documentation of the
API: Java notebooks, running on the IJava kernel of Jupyter, that drive a
real CARLA server and print what they get back.

| Notebook | What it does |
|---|---|
| `01_discovery` | the library on the classpath, the server reached, the methods the binding adds |
| `02_route` | the topology of the map in one round trip and the A\* route planner over it |
| `03_pedestrians` | walking a pedestrian by hand and letting the AI controller walk it |
| `04_location_anomaly_and_rl` | why `getLocation()` reads `(0,0,0)` right after a spawn, and a pure RL loop by hand |
| `05_rl_environment` | the `CarlaEnv` of the **java-rl-dqn-to-rainbow** project inside the notebook |
| `06_sensors` | the sensors of CARLA, ported from the official video *An in depth look at CARLA's sensors*: a camera with a callback and its window, the catalog of the cameras, the LIDAR and the collision sensor |

```powershell
powershell -ExecutionPolicy Bypass -File notebooks\install-kernel.ps1
jupyter lab --notebook-dir=notebooks
```

## Tests

The test suite is split in two layers along the same line as the
build itself: pure Java unit tests run by default, and anything
that touches the native bridge or a running CARLA simulator
requires explicit profiles.

| Command | What runs | Prerequisites |
|---|---|---|
| `mvn test` | Pure Java unit tests (75 tests) — value object field access, builder semantics, validation, exception types, and the parts of the API that do not call into `CarlaNative` | None |
| `mvn -Pnative -Pintegration-tests verify` | All unit tests + native-bridge round-trip tests (`ValueTypesIT`, `WorldSettingsIT`, `WeatherParametersIT`) + CARLA integration tests (`CarlaConnectionIT`, `CarlaSpawnSensorIT`) | `carla-sdk/` on `CARLA_INCLUDE_DIR` / `CARLA_LIB_DIR`; CARLA simulator running on `localhost:2000` |
| `mvn -Pnative test` | All unit tests + the container integration tests (`CarlaContainerTest`) — the same API, against a CARLA server started as a container | `carla-sdk/` on `CARLA_INCLUDE_DIR` / `CARLA_LIB_DIR`; Docker for the container tests, which are skipped without it |
| `mvn -Pintegration-tests verify` | All unit tests + CARLA integration tests (no native marshalling tests, so the `.dll` is never built) | CARLA simulator running on `localhost:2000` |

The native-bridge round-trip tests live under
`src/integration-test/java/` because they pull in the
`jniCarlaNative` shared library through `Loader.load()` at class
init time. If the library is missing, the `CarlaNative` static
initializer fails with `UnsatisfiedLinkError` and the whole test
class breaks; there is no graceful per-test skip path. Keeping
those tests behind `-Pnative` is what makes the default
`mvn test` green on machines that do not have the native build
ready.

The `WorldSettingsTest` and `WeatherParametersTest` files in
`src/test/java/` are now empty placeholder classes pointing at
their `*IT` counterparts in `src/integration-test/java/`. They
are kept so package-private references from other test files
keep compiling without churn; new native-touching tests should
be added as `*IT` classes.

### Tests with Testcontainers

`src/test/java/.../CarlaContainerTest.java` holds the tests that need
no simulator on the host: Testcontainers starts the official CARLA image
and the tests talk to it through the mapped port.

```bash
mvn -Pnative test
```

- The image is `carlasim/carla:0.9.16`, the exact version the project
  targets. It is pulled on the first run (~8.6 GB) and then reused.
- The simulator renders with the GPU: the container is started with the
  `nvidia` runtime when the Docker daemon has it. Otherwise it renders
  with the software Vulkan of the image, which is slower but works.
  Use `-Dcarla.container.runtime=<runtime>` to force a runtime, or an
  empty value to use the default runtime of the daemon.
- The container renders offscreen (`-RenderOffScreen`) and without sound,
  and the ports 2001 and 2002 of the host are published on the same
  numbers of the container: the client of CARLA always looks for the
  streaming there (see the gotchas above). They have to be free.
- `-Dcarla.container.image=<image>` changes the image.
- **Without Docker the tests are skipped, not failed.** The class is
  gated by two JUnit assumptions: one needs a Docker daemon, the other
  needs the native library of this platform (the `native` profile
  builds it). A failed assumption skips the tests, so `mvn test` stays
  green on a machine that has neither.

The tests cover the connection, the map, the topology, the route
planner, the spawn of a vehicle (including the frame the client reads
the actors from), the spawn of a walker and its manual control, the
spectator (read and moved), the AI controller of a pedestrian, the
lookup of an actor by its id, and the maps and the versions of the
server.

## Project Files

- `src/main/cpp/CarlaBridge.h`
- `src/main/cpp/CarlaBridge.cpp`
- `src/main/java/org/carla/javacpp/binding/CarlaNative.java`
- `src/main/java/org/carla/javacpp/api`
- `src/main/java/org/carla/javacpp/agents/navigation`
- `src/main/java/org/carla/javacpp/examples/java`
- `src/main/java/org/carla/javacpp/examples/python/original`

More detail is in [docs/WORKFLOW.md](docs/WORKFLOW.md).

## License and Third-Party Components

The Java source, the C++ bridge, and the Maven build configuration
in this repository are released under the **Apache License 2.0**
— see the [`LICENSE`](LICENSE) file at the project root and the
`<license>` block in [`pom.xml`](pom.xml).

The compiled native bridge (`libjniCarlaNative.so` /
`jniCarlaNative.dll`) and the Maven artifact itself depend on
several third-party components, each with its own license. The
high-level attributions are summarised in [`NOTICE`](NOTICE), and
the full license texts are reproduced in
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md). At a glance:

- **CARLA Simulator** (C++ client SDK + Python examples) — MIT
- **JavaCPP** (Maven plugin and runtime) — Apache 2.0
- **Boost C++ Libraries** (Linux: `boost_filesystem`) — BSL 1.0
- **Recast & Detour** (navigation mesh + pathfinding) — Zlib
- **Windows Shell Lightweight Utility API** (Windows: `Shlwapi`)
  — Microsoft proprietary; no redistribution required when
  dynamically linking
- **GNU C Library** (Linux: `pthread`, `dl`) — LGPL 2.1+;
  dynamically linked from the system library, no source bundled

The `LICENSE`, `NOTICE`, and `THIRD_PARTY_NOTICES.md` files are
also packaged inside the published JAR at `META-INF/` (see
the `<resources>` block in `pom.xml`), so consumers always have
the attribution clauses available next to the compiled bytecode.

If you find a missing or inaccurate attribution, please open a
pull request before the next release.

## Generate API Documentation

The public surface of this project is documented in two ways:

- **Javadoc** for the Java API (`org.carla.javacpp.api`).
- **Doxygen** for the C++ native bridge (`src/main/cpp/CarlaBridge.h`).

The Javadoc is configured in `pom.xml` through
`maven-javadoc-plugin`, and the Doxygen config lives at
`docs/Doxyfile`. The Maven configuration excludes the auto-generated
`org.carla.javacpp.binding` package and the
`org.carla.javacpp.examples` package (which is not part of the
public library), so only the user-facing API is documented.

### Generate Javadoc (Java API)

From the project root, with `JAVA_HOME` pointing at JDK 17+ and
`mvn` on the `PATH`:

```powershell
mvn javadoc:javadoc
```

The generated HTML is written to:

```text
target/site/apidocs/index.html
```

To package a browsable JAR alongside the library JAR (without
re-running the Javadoc toolchain by hand), use:

```powershell
mvn javadoc:jar
```

The JAR is written to:

```text
target/carla-simulator-javacpp-VERSION-javadoc.jar
```

On Windows, if you keep the JDK inside `tools\jdk-17` as the
build instructions describe, the full one-liner is:

```powershell
cmd.exe /s /c "set `"JAVA_HOME=%~dp0tools\jdk-17`" && set `"PATH=%~dp0tools\jdk-17\bin;%PATH%`" && mvn javadoc:javadoc"
```

### Generate Doxygen (C++ Native Bridge)

`docs/Doxyfile` is a Doxygen configuration that scans
`src/main/cpp/CarlaBridge.h` and `src/main/cpp/CarlaBridge.cpp` and
writes the HTML output to `docs/api/cpp/`.

Doxygen is the only external tool required; the JDK is not used.
Install it from <https://www.doxygen.nl/download.html> (or via
your package manager of choice), then run from the project root:

```powershell
doxygen docs/Doxyfile
```

The output is written to:

```text
docs/api/cpp/index.html
```

`docs/api/` is listed in `.gitignore`; the generated HTML is a
local build artifact and should not be committed.

## Description used when the components will be published

* See [Uploading a GPG key to keys.openpgp.org](docs/uploading-gpg-key-to-keys-openpgp-org.md) too.

Publish Component:
`carla-simulator-javacpp-VERSION`

Description:
```text
CARLA Simulator integrated using JavaCPP. Version 0.3.0 - Java binding and Java facade for the CARLA C++ client SDK.
Links:
- https://carla.org/
- https://github.com/bytedeco/javacpp
```

Upload the file:
`./target/central-bundle-VERSION.zip`

### TODO

The walker API is bound and usable. The pedestrian can be driven by
hand — `World.spawnWalker(...)`, `World.getRandomLocationFromNavigation()`,
`Walker.applyControl(...)` and the `WalkerControl` factories — the same
way the Python client drives a walker with `walker.apply_control()`.

The *walker controller* of the C++ client is bound too, the agent that
walks a navigation path by itself. It has to be created with the walker
it drives as its parent, otherwise the server refuses to start it:

```java
var blueprint = world.getBlueprintLibrary().find("controller.ai.walker");
try (var controller = world.spawnWalkerController(blueprint, walker.getTransform(), walker)) {
    controller.start();
    controller.goToLocation(destination);
    controller.setMaxSpeed(1.4f);
}
```

The order matters: the walker only joins the navigation mesh when the
controller starts, so the speed and the target have to be set after
`start()`.

What is still missing is listed in [docs/API-GAPS.md](docs/API-GAPS.md):
the tick listeners and the world snapshot, the traffic lights, the
attributes of the actors, the light and the physics controls of the
vehicle, the landmarks and the road marks of the map, and the value
types that come with them.
