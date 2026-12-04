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
| [06_sensors](06_sensors.ipynb) | The sensors of CARLA, ported from the official video *An in depth look at CARLA's sensors*: a camera with a callback and its window, the catalog of the cameras, the LIDAR, and then **every sensor of the server at the same time**, each one in its own panel. | no |
| [07_driving_console](07_driving_console.ipynb) | A driving console: the keyboard drives the car, the commands are on the screen, and the four sensors of a ring buffer follow it, live. | no |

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

The renderer is the other half of the story: the container needs the
Vulkan driver of the NVIDIA card. Without the `nvidia_icd.json` of the
host, Unreal falls back to the software Vulkan of the image, the log
says `lavapipe is not a conformant vulkan implementation`, and the
first world **never arrives**. On WSL2 the ICD comes with the NVIDIA
driver installed in the distribution
(`/usr/share/vulkan/icd.d/nvidia_icd.json` and `/usr/lib/wsl/lib`), not
with the container runtime alone — `nvidia-smi` works in the container
even when the renderer has no GPU. With the GPU the world is there in a
few seconds; without it, expect the client to time out.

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

Measured on a CARLA 0.9.16 server: the simulation advanced 1192 frames on
its own in four seconds in asynchronous mode, and **zero** in synchronous
mode. A frozen simulator is not busy: it is waiting for a tick.

The notebooks of this repository keep the world asynchronous between the
cells:

- the first cell of every notebook puts the world back into asynchronous
  mode, which is also the recovery of a simulator left frozen by a previous
  run — a kernel that was interrupted or killed never runs its shutdown
  hook;
- the synchronous mode is enabled only in the cells that tick, and it is
  disabled again at the end of the same cell;
- notebooks 03 and 04 also register a shutdown hook that restores the
  asynchronous mode when the kernel is stopped, even in the middle of a
  notebook.

The fixed delta goes to null together with the mode, so the server applies
the change without waiting for a frame. With the delta still set, the C++
client ticks the world up to thirty times, waiting for the server to apply
it — and every one of those ticks waits for the timeout of the client.

When a server is already frozen, this is the one-liner that brings it back
(the timeout is short, so it does not hang):

```java
var client = new org.carla.javacpp.api.Client("localhost", 2000);
client.setTimeout(java.time.Duration.ofSeconds(10));
var world = client.getWorld();
world.applySettings(world.getSettings().synchronousMode(false).fixedDeltaSeconds(null));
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
C++ client (`Client.loadWorld`, `MapTopology.getTopology`,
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
// The route has one point per segment of the road graph - eight points
// for a route of 370 meters - so it is sampled every two meters to get
// a line that covers the whole path, and the shapes go half a meter
// above the road: a shape drawn exactly on the surface is hidden by it.
for (int i = 1; i < route.size(); i++) {
    var a = route.get(i - 1).waypoint().getTransform().location();
    var b = route.get(i).waypoint().getTransform().location();
    int steps = (int) Math.ceil(Math.hypot(b.x() - a.x(), b.y() - a.y()) / 2.0);
    for (int s = 1; s <= steps; s++) {
        double t = (double) s / steps;
        debug.drawPoint(new Location(a.x() + (b.x() - a.x()) * t,
                                     a.y() + (b.y() - a.y()) * t,
                                     a.z() + (b.z() - a.z()) * t + 0.5),
                        0.12f, Color.green(), 600f, true);
    }
}
```

The drawing happens on the **server**, so the route shows up in the
view of the spectator and never in the images of the sensors. Two
defaults are worth knowing: a negative life time keeps a shape on the
server forever, and a persistent shape survives the end of its life
time — so the route of a previous run stays on the screen until
`clearDebugShapes()` is called.

The **height of the shape matters**: the waypoints of the route are on
the surface of the road, and a shape drawn exactly there is hidden by
the road itself. Half a meter above it, the route shows up from any
camera — measured, 190 points at the height of the waypoints are not
drawn at all, and the same points half a meter above cover the whole
route.

The **size of a point is a size on the screen**: the simulator anchors
the point to the screen and draws a square of `size * 100` pixels, so
`0.12` is a marker of twelve pixels, whatever the distance to the
camera, and `2.0` would cover two hundred pixels — a block on the
ground. A **line**, on the other hand, is drawn in the world: its
length and its thickness are in meters.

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
            var p = wp.getTransform().location();
            debug.drawPoint(new Location(p.x(), p.y(), p.z() + 0.5),
                            0.12f, Color.green(), 2f, false);
        }
    }
}
```

The points live for two seconds and are not persistent, so the line
follows the car instead of piling up behind it. Every waypoint of the
list is a handle of its own, and the waypoint of the ego has to be
closed at the end of the step. They go half a meter above the road, like
the route of notebook 02: a shape drawn exactly on the surface of the
road is hidden by it.

### 05_rl_environment

The `CarlaEnv` of the project running inside the notebook: DJL for the
observation tensor and the embedded CPython for the action space. It
needs the RL project and its dependencies.

### 06_sensors

The sensors of CARLA, ported from the official video
[An in depth look at CARLA's sensors](https://www.youtube.com/watch?v=om8klsBj4rc)
(CARLA Simulator, 13/06/2022). The chapters of the video are the cells of
the notebook: the boilerplate code, the offset of the sensor, the callback,
the camera, the window, the other camera types, the LIDAR and the other
sensors.

The window of the video is a window of OpenCV (`cv2.imshow`); here it is a
window of Swing, fed by the listener of the camera:

```java
camera.listen(image -> {
    var buffered = image.toBufferedImage();
    SwingUtilities.invokeLater(() -> label.setIcon(new ImageIcon(buffered)));
});
```

The callback also writes the frames to `out/`, next to the notebook, and
the last one to `out/last.png` — the markdown cell right after the loop
shows it. The folder is in the `.gitignore`: the recording of a run is a
few dozen megabytes, and it is data, not documentation.

The catalog of the cameras comes from the server, and the notebook lists
all of them. The binding reads the frames of **all six** of them: the
native layer takes the id of the blueprint instead of a hardcoded
`sensor.camera.rgb`, and the id travels inside the handle, so
`World.spawnCamera` opens the depth, the semantic segmentation and the
instance segmentation cameras as well.

The RADAR, the GNSS and the lane invasion sensor have a handle of their
own, the way the LIDAR has one: a detection is not a point in a cloud,
a GNSS reading is not a transform, and a lane crossing is not an image.

### Every sensor at the same time

The last scene of the notebook puts **nine** more sensors in the same
scene — the three cameras that were missing, the optical flow, the DVS,
the RADAR, the GNSS and the lane invasion sensor — next to the RGB camera
and the LIDAR that were already there. Nine sensors, one scene, one sheet.

The CARLA 0.9.16 server does not carry all of them at once, and the
notebook measures the limits before it draws the sheet. The limit that is
real is the **optical flow camera**: it takes the server down at 400x300 —
an access violation on the first tick — and it only works at 800x600. The
*number* of cameras is not the limit: a probe with **six cameras alive at
the same time**, five of them on one car, delivered every frame with the
ticks, and the server stayed up.

So the scene is built in **three rounds**, with three cars side by side,
each one in its own lane — the flow camera is the fragile one, so it goes
last, alone, inside a `try`:

| Round | Car of the video | Car of the cameras | Car of the sensors |
| --- | --- | --- | --- |
| the scene | RGB, LIDAR | — | lane invasion |
| 1 | RGB, LIDAR | depth, semantic segmentation, instance segmentation | RADAR, GNSS |
| 2 | RGB, LIDAR | DVS | — |
| 3 | RGB, LIDAR | optical flow | — |

The street comes from the map. The lane invasion sensor is computed on
the client, with the OpenDRIVE of the server, so the client only finds
the crossing if the car drives over a marking — and a marking only
exists where the map has one. The waypoint with a neighbour on both
sides is a lane with a marking on both sides, and that is where the car
of the sensors is born and crosses the line on purpose. The sensor has
to be created and listened to **before the first tick**: created with
the car already moving, it never fires (measured: zero callbacks).

Each sensor is an actor of the server with its own handle and its own
listener thread, and each one reads the same light in its own way. The
notebook puts them side by side in one sheet of five columns, and every
panel is the data the sensor delivered, with the math of the sensor
applied in Java:

| Panel | What it shows |
| --- | --- |
| RGB camera | the frame, as it came |
| Depth | the 24 bits of the pixel turned into meters, on a color ramp |
| Semantic segmentation | the tag of every pixel, on the palette of CityScapes |
| Instance segmentation | one color per actor, taken from its id |
| Optical flow | the hue of the direction and the saturation of the magnitude |
| DVS events | the events themselves, the brightness that changed |
| LIDAR | the cloud seen from above, with the color of the video |
| RADAR | the detections seen from above, the red ones approaching |
| GNSS track | the path of the car on the Earth, in meters |
| Lane invasion | the crossings and the markings of the last event |

The sheet is written to `out/all_sensors.png`, next to the notebook, and
the markdown cell after the scene shows it.

**The gotcha of the optical flow.** The components of the flow are
**normalized**: the motion in pixels is the component times the size of the
image, so a displacement of ten pixels in an image of 800 pixels is `0.0125`
in the raw component. The magnitude of the panel is therefore measured in
**pixels** — with the raw component, a threshold of half a pixel rejects
every pixel of the frame and the panel comes out black (measured: the raw
component never goes over `0.08`, and the frame has 480 000 pixels). The
binding has the two scales ready: `flowXAt` gives the normalized component
and `flowXPixelsAt` gives the displacement in pixels.

### 07_driving_console

A driving console: the keyboard drives the car, and the sensors follow it,
live, in the panels on the right of the window.

The notebook 06 shows the sensors as a **sheet** — one picture, one run. This
one turns them into a **game**. The port of `manual_control.py`, the Python
example of CARLA: the same keys, the same steering cache, the same three
blocks of the HUD.

| Key | What it does |
| --- | --- |
| `W` / `↑` | throttle |
| `S` / `↓` | brake |
| `A` / `D` / `←` / `→` | steer left and right |
| `SPACE` | hand brake |
| `Q` | reverse gear |
| `1` … `5` | the sensors of the player, on and off |
| `R` | respawn the car on the road |
| `ESC` | quit the console |

The RGB camera is the screen of the game and it is always on. The other
sensors — depth, semantic segmentation, instance segmentation, DVS and
optical flow — are the ones of the player: pressing the key of a sensor
turns it on, pressing it again turns it off, and **any number of them can
be on at the same time**. The panels fill in the order the sensors were
turned on:

| The keys | The panels |
| --- | --- |
| `1` | `1` |
| `1` `2` | `1 2` |
| `1` `2` `3` `4` `5` | `1 2 3 4 5` — every sensor at once |
| `2` | `1 3 4 5` |

**There is no limit of four.** It was measured, with the probes of the lab:
six cameras alive at the same time — the RGB one and the five of the player
— all of them delivering their frames, and the server of CARLA 0.9.16 stayed
up. The limit that is real is the size of the optical flow camera, and it is
the reason the flow is born at 800x600.

Two things make this notebook different from the others:

- it runs the server in the **asynchronous mode**, the way a game does — the
  server ticks by itself, and the notebook sends the commands of the keyboard
  and draws what the sensors deliver;
- it runs in a **thread of its own**, so the notebook does not block on the
  game: the window keeps running between the cells, and the last cell stops
  it.

The keyboard is a `KeyListener` on the window — a Java game does not read the
console. The keys that are **down** drive the car, and the keys that are a
**command** (the sensors, the reverse gear, the respawn, the quit) go into a
queue that the thread of the console reads: the sensors of the server have to
be spawned and destroyed by the thread that owns the world.

The canvas of the window is written to `out/driving_console.png`, next to the
notebook, and the markdown cell after the scene shows it.

## The imports of a notebook

The **first cell of every notebook** holds the imports, and they stay in
effect for the cells that follow — the kernel keeps the compilation
context of the notebook, so the cells use the short names
(`new Client(...)`, not `new org.carla.javacpp.api.Client(...)`).

```java
import java.time.Duration;

import org.carla.javacpp.api.Client;
import org.carla.javacpp.api.MapTopology;
```

Run the cells from the top: a cell that uses a variable of a previous one
needs that one to have run, and so does a cell that uses an import of the
first one.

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
on the classpath — without them the class of the environment is found
but does not load (`NoClassDefFoundError: org/slf4j/LoggerFactory`), and
notebook 05 cannot even compile its imports.

The list of the dependencies is the one of Maven:

```powershell
mvn -f C:\path\to\java-rl-dqn-to-rainbow\pom.xml `
    dependency:build-classpath -Dmdep.outputFile=classpath.txt
```

and the classpath of the kernel is the classes of the project plus that
file:

```powershell
$deps = (Get-Content classpath.txt -Raw).Trim()
powershell -ExecutionPolicy Bypass -File notebooks/install-kernel.ps1 `
    -ExtraClasspath "C:\path\to\java-rl-dqn-to-rainbow\target\classes;$deps"
```

## Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| `Kernel died before replying to kernel_info` | The JVM argument file of the kernel has Windows paths with backslashes, and the JVM treats the backslash as an escape character. | Re-run `install-kernel.ps1`: it writes the classpath with forward slashes. |
| `client.getWorld()` times out | The server is not ready yet, or the streaming ports are not published. | Wait for the first world (30 to 60 s without a GPU), and publish 2001 and 2002 of the host. |
| The world arrives, but the actors read `(0,0,0)` | The state comes from the last frame the client received. | Tick the world (`world.tick()`) and read again. |
| `not attached to walker` | The AI controller was created without a parent. | Spawn it with the walker: `spawnWalkerController(blueprint, transform, walker)`. |
| `NAV: failed to set max speed` | The speed was set before the controller started. | Call `start()` first, then `setMaxSpeed()` and `goToLocation()`. |
| The spectator is not the actor `0` | The server assigns the id of the spectator. | Look it up by its type id (`spectator`), not by a fixed id. |
| The simulator freezes, or the view goes black | The world was left in the synchronous mode: the server only advances the simulation when a client ticks it. | Run the first cell of any notebook: it puts the world back into asynchronous mode. See [The synchronous mode and the frozen simulator](#the-synchronous-mode-and-the-frozen-simulator). Restarting the simulator also works. |
| The Jupyter kernel keeps the simulator frozen after the notebook | The kernel holds the client, and the world is still in the synchronous mode. | Run the first cell of the notebook again — it restores the asynchronous mode — or shut the kernel down: the shutdown hook of notebooks 03 and 04 restores it too. |
