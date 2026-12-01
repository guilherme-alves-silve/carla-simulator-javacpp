# Notebooks

Java notebooks that drive CARLA through the binding of this repository,
inside Jupyter. They are the executable documentation of the API: every
notebook is a short script that talks to a real CARLA server and prints
what it got back.

| Notebook | What it does | Needs the RL project |
| --- | --- | --- |
| [01_discovery](01_discovery.ipynb) | The library on the classpath, the server reached, the methods the binding adds on top of the upstream C++ client. | no |
| [02_route](02_route.ipynb) | The topology of the map in one round trip and the A\* route planner over it. | no |
| [03_pedestrians](03_pedestrians.ipynb) | Walking a pedestrian by hand and letting the AI controller walk it. | no |
| [04_location_anomaly_and_rl](04_location_anomaly_and_rl.ipynb) | Why `getLocation()` reads `(0,0,0)` right after a spawn, and a pure RL loop written by hand. | yes |
| [05_rl_environment](05_rl_environment.ipynb) | The `CarlaEnv` of the **java-rl-dqn-to-rainbow** project running inside the notebook, with DJL and the embedded CPython. | yes |

The last two need the **java-rl-dqn-to-rainbow** project on the classpath
as well: the action space, the reward function and the environment come
from it. See [The notebooks that need the RL project](#the-notebooks-that-need-the-rl-project).

## Requirements

- a CARLA server on `localhost:2000` (the version the project targets is
  0.9.16);
- the JARs of this repository, built with `scripts/build-javacpp.ps1`
  (Windows) or `scripts/build-javacpp.sh` (Linux);
- Python 3.10+ with JupyterLab;
- the Java kernel of Jupyter, installed by the script below.

## 1. Install the kernel

The notebooks are Java notebooks: they need the
[IJava](https://github.com/SpencerPark/IJava) kernel and a classpath with
the binding, its native library and the JavaCPP runtime. The script puts
all of it in place, reading the versions from the POM:

```powershell
powershell -ExecutionPolicy Bypass -File notebooks/install-kernel.ps1
```

```bash
bash notebooks/install-kernel.sh
```

It installs the kernel as `java-carla` (the name the notebooks ask for)
in the kernel directory of Jupyter, and copies the libraries next to it:

- the IJava kernel jar (downloaded from Maven Central when it is not
  there yet);
- `carla-simulator-javacpp-<version>.jar` and its native counterpart for
  this platform, from `jars/`;
- the JavaCPP runtime, the classes and the natives of this platform.

The script needs the JARs of the binding: run the build script first, or
`mvn -Pnative package`, if `jars/` is empty.

## 2. Have a CARLA server

The notebooks talk to `localhost:2000`. If CARLA is not running on the
host, the official image does the job:

```bash
docker run -d --name carla \
    -e XDG_RUNTIME_DIR=/tmp --shm-size=8g \
    -p 2000:2000 -p 2001:2001 -p 2002:2002 \
    carlasim/carla:0.9.16 \
    /bin/bash CarlaUE4.sh -RenderOffScreen -nosound -quality-level=Low
```

Two things are not optional there:

- **`-RenderOffScreen`**: without it the Unreal renderer aborts, there is
  no display in a container;
- **the ports 2001 and 2002 published on the same numbers of the host**:
  the client of CARLA always looks for the streaming server there, and
  the world is delivered through that connection. With the RPC on 2000
  the streaming is on 2001, and the second client on 2002. Publish them
  as they are, or `client.getWorld()` times out even though the RPC
  answers.

`XDG_RUNTIME_DIR=/tmp` is needed too: without it the server dies looking
for the runtime directory of the sound system.

The container renders with the software Vulkan of the image, so the first
world takes **30 to 60 seconds** to arrive. The notebooks give the client
a 60 second timeout for that reason. With the `nvidia` runtime of the
Docker daemon the server renders with the GPU and the world is there in a
few seconds.

To stop it:

```bash
docker rm -f carla
```

The integration tests of the repository start the same server by
themselves, so a simulator running on the host is not needed for them:

```bash
mvn -Pnative test
```

They are skipped, and not failed, when Docker is not available or when
the native library of the platform was not built — see the *Tests with
Testcontainers* section of the [README](../README.md).

## 3. Run the notebooks

```bash
jupyter lab --notebook-dir=notebooks
```

The kernel shows up as *Java (CARLA)*. Run the cells from the top: the
notebooks keep their state in the kernel, so a cell that uses a variable
of a previous one needs that one to have run.

Without a browser, the cells run against the kernel and print their
output:

```bash
python notebooks/run_nb.py notebooks/03_pedestrians.src
```

And to refresh the outputs stored in a notebook, execute it with
`nbconvert`:

```bash
jupyter nbconvert --to notebook --execute --inplace \
    --ExecutePreprocessor.kernel_name=java-carla notebooks/03_pedestrians.ipynb
```

## The synchronous mode and the frozen simulator

A world in the **synchronous mode** only advances when a client ticks it.
That is what makes a run deterministic, and it is what the notebooks use to
walk a pedestrian or to run the RL loop by hand.

The catch is that a world left in the synchronous mode **freezes the
simulator**: the server waits for a tick that never comes, so the view of
the simulator stops moving, and it stays frozen or black when no client
ticks at all. The same happens when the client that owned the simulation
dies — the Jupyter kernel is stopped, the notebook is closed — because the
server keeps waiting for the ticks of a client that is gone.

The notebooks of this repository restore the asynchronous mode:

- notebook 01 restores it in the cell that enables it;
- notebooks 03 and 04 restore it in the last cell, and register a shutdown
  hook that restores it when the kernel is stopped, even in the middle of
  the notebook.

When a server is already frozen, this is the one-liner that brings it back
(the timeout is short, so it does not hang):

```java
var client = new org.carla.javacpp.api.Client("localhost", 2000);
client.setTimeout(java.time.Duration.ofSeconds(10));
var world = client.getWorld();
world.applySettings(world.getSettings().synchronousMode(false));
System.out.println("sync = " + world.getSettings().synchronousMode());
```

The environment of the project (`CarlaEnv`) does the same on its own: it
keeps the settings it found and restores them when it is closed.

## The source of a notebook

Each notebook has a `.src` file next to it: the editable source, with the
cells separated by a line of three percent signs and a `#MD` marker for
the markdown ones. `make_nb.py` builds the `.ipynb` from it:

```bash
python notebooks/make_nb.py 03_pedestrians notebooks/03_pedestrians.src
```

The generator writes the notebook without outputs, which is why the
outputs are refreshed with `nbconvert` and not with the generator.

## What each notebook shows

### 01_discovery

The library on the classpath, the native DLL extracted from the JAR, the
server reached, and the methods the binding adds on top of the upstream
C++ client (`Client.loadWorld`, `Map.getTopology`,
`World.getRandomLocationFromNavigation`, `World.getSpectator`,
`World.spawnWalker`, `Walker.applyControl`). It ends by loading another
map and by putting the world in synchronous mode — and by putting it back
in asynchronous mode right away, because a world left in synchronous mode
freezes the simulator.

The probe of the `CarlaEnv` of the RL project is optional: it prints
`(not on the classpath)` when the project is not there, instead of
failing the cell.

### 02_route

The topology of the map in a single round trip, and the A\* route
planner over it: the route, its maneuvers and its length. The route is
planned between the two spawn points that are the farthest apart, so it
has maneuvers in it.

The last cells draw the route **in the window of the simulator**, with
the debug helper of the world:

```java
var debug = world.getDebugHelper();
debug.clearDebugShapes();
for (var entry : route) {
    debug.drawPoint(entry.waypoint().getTransform().location(), 0.6f, Color.green(), 120f, true);
}
```

The drawing happens on the **server**, so the route shows up in the
view of the spectator and never in the images of the sensors. Two
defaults are worth knowing: a negative life time keeps a shape on the
server forever, and a persistent shape survives the end of its life
time — so the route of a previous run stays on the screen until
`clearDebugShapes()` is called.

### 03_pedestrians

A pedestrian spawned on the navigation mesh, walked by hand with
`Walker.applyControl(WalkerControl.forward(...))`, the control read back
from the server, and then the same pedestrian walked by the AI
controller. The last cell puts the world back in asynchronous mode and
destroys the actors it spawned.

The controller has to be created with the walker it drives as its
parent, and its speed and target only work **after** `start()`:

```java
var controller = world.trySpawnWalkerController(controllerBp, spawnTransform, walker);
controller.start();
controller.setMaxSpeed(1.4f);
controller.goToLocation(destination);
```

A controller without a parent is created all the same, but the server
refuses to start it (`not attached to walker`), and a speed set before
`start()` is ignored (`NAV: failed to set max speed`).

### 04_location_anomaly_and_rl

Why `getLocation()` reads `(0,0,0)` right after a spawn: the state of an
actor comes from the last frame the client received, and a frame that
does not exist yet reads as the origin. One `world.tick()` is enough to
get the real transform.

The second half is a pure RL loop written by hand, with the action space
and the reward function of the project. It needs the RL project. The last
cell puts the world back in asynchronous mode, so the simulator keeps
running on its own after the notebook.

The loop also draws what the agent is doing, the way the tutorial
[Self-driving in Carla: Tutorial 4+](https://www.youtube.com/watch?v=xpGfje_HHgI)
does it: the waypoints of the road ahead of the ego (the navigation
route it follows) are drawn in green, and the telemetry of the step
(reward and speed) floats above the car.

```java
try (var ahead = wpx.next(2.0)) {
    for (int i = 0; i < Math.min(ahead.size(), 12); i++) {
        try (var wp = ahead.get(i)) {
            debug.drawPoint(wp.getTransform().location(), 0.5f, Color.green(), 2f, false);
        }
    }
}
```

The points live for two seconds and are not persistent, so the line
follows the car instead of piling up behind it. Every waypoint of the
list is a handle of its own, and the waypoint of the ego has to be
closed at the end of the step.

### 05_rl_environment

The `CarlaEnv` of the project running inside the notebook: DJL for the
observation tensor and the embedded CPython for the action space. It
needs the RL project and its dependencies.

## The notebooks that need the RL project

Notebooks 04 and 05 use `br.com.guialves.rflr.*`, the classes of the
**java-rl-dqn-to-rainbow** project. Add it to the classpath of the
kernel:

```powershell
powershell -ExecutionPolicy Bypass -File notebooks/install-kernel.ps1 `
    -ExtraClasspath 'C:\path\to\java-rl-dqn-to-rainbow\target\classes'
```

The entries are appended to the classpath of the kernel, separated by
`;` on Windows and by `:` on Linux. The RL project also needs its own
dependencies (DJL, the CPython bridge, the JavaCPP natives of CPython)
on the classpath.

## Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| `Kernel died before replying to kernel_info` | The JVM argument file of the kernel has Windows paths with backslashes, and the JVM treats the backslash as an escape character. | Re-run `install-kernel.ps1`: it writes the classpath with forward slashes. |
| `client.getWorld()` times out | The server is not ready yet, or the streaming ports are not published. | Wait for the first world (30 to 60 s without a GPU), and publish 2001 and 2002 of the host. |
| The world arrives, but the actors read `(0,0,0)` | The state comes from the last frame the client received. | Tick the world (`world.tick()`) and read again. |
| `not attached to walker` | The AI controller was created without a parent. | Spawn it with the walker: `spawnWalkerController(blueprint, transform, walker)`. |
| `NAV: failed to set max speed` | The speed was set before the controller started. | Call `start()` first, then `setMaxSpeed()` and `goToLocation()`. |
| The spectator is not the actor `0` | The server assigns the id of the spectator. | Look it up by its type id (`spectator`), not by a fixed id. |
| The simulator freezes, or the view goes black | The world was left in the synchronous mode: the server only advances the simulation when a client ticks it. | Restore the asynchronous mode, see [The synchronous mode and the frozen simulator](#the-synchronous-mode-and-the-frozen-simulator). Restarting the simulator also works. |
| The Jupyter kernel keeps the simulator frozen after the notebook | The kernel holds the client, and the world is still in the synchronous mode. | Run the last cell of the notebook, or shut the kernel down: the shutdown hook of notebooks 03 and 04 restores the asynchronous mode. |
