# Build and Local Usage Workflow

This document records the workflow that is actually used by this project.

## What This Project Builds

The supported integration is:

```text
Java API -> JavaCPP JNI -> small C++ bridge -> CARLA C++ client SDK -> CARLA simulator
```

JavaCPP is used to generate and compile the JNI layer for `CarlaNative`.
This project does not currently generate Java classes from the full CARLA SDK headers with the JavaCPP Parser.

Navigation primitives such as `MapTopology` and `Waypoint` are backed by the original CARLA C++ client SDK (`carla::client::Map` and `carla::client::Waypoint`). Higher-level route planning is intentionally left outside the bridge; the bridge exposes the SDK primitives needed to build it in Java.

## External Files

Keep these files out of Git:

- `carla-sdk/`
- `CARLA_*/`
- `target/`
- `tools/`
- generated JARs and DLLs

The expected local CARLA SDK layout is:

```text
carla-sdk/
  include/
    carla/...
    boost/...
  lib/
    carla_client.lib
    rpc.lib
    Recast.lib
    Detour.lib
    DetourCrowd.lib
    DetourTileCache.lib
```

The local Windows CARLA build/SDK used by this project was produced with help from this tutorial:

- [Building CARLA from Source on Windows 10/11 with Visual Studio 2022](https://wambitz.github.io/tech-blog/carla/python/c%2B%2B/simulation/autonomous-vehicles/2024/09/29/carla-win11.html)

Important distinction: the tutorial was used as build guidance, but this project used a full local `git clone` of the CARLA source repository. The integration did not start from a small copied SDK alone. For this JavaCPP bridge, only the LibCarla/C++ client SDK output was needed, so the local SDK below was assembled from the cloned and compiled CARLA tree.

## How `carla-sdk` Was Assembled

After compiling the needed LibCarla/C++ client SDK pieces from the full CARLA source tree, this PowerShell script was used to copy the required headers, libraries, and DLLs into a smaller local SDK folder:

```powershell
$CARLA="C:\Users\vboxuser\Documents\carla-source-full-0.9.16"
$DEST="C:\Users\vboxuser\Documents\carla-sdk"

Write-Host "Creating folders..."

New-Item -ItemType Directory -Force "$DEST\include" | Out-Null
New-Item -ItemType Directory -Force "$DEST\lib" | Out-Null
New-Item -ItemType Directory -Force "$DEST\bin" | Out-Null

Write-Host "Copying headers..."

Copy-Item `
    "$CARLA\LibCarla\source\*" `
    "$DEST\include\" `
    -Recurse -Force

Copy-Item `
    "$CARLA\Unreal\CarlaUE4\Plugins\Carla\CarlaDependencies\include\*" `
    "$DEST\include\" `
    -Recurse -Force

Write-Host "Copying libraries..."

Copy-Item `
    "$CARLA\PythonAPI\carla\dependencies\lib\*.lib" `
    "$DEST\lib\" `
    -Force

Copy-Item `
    "$CARLA\Unreal\CarlaUE4\Plugins\Carla\CarlaDependencies\lib\*.lib" `
    "$DEST\lib\" `
    -Force

Write-Host "Searching DLLs..."

Get-ChildItem `
    $CARLA `
    -Recurse `
    -Filter *.dll `
    | ForEach-Object {
        Copy-Item $_.FullName "$DEST\bin\" -Force
    }

Write-Host ""
Write-Host "Finished."
Write-Host ""
Write-Host "Include: $DEST\include"
Write-Host "Lib:     $DEST\lib"
Write-Host "Bin:     $DEST\bin"
```

In this repository, that SDK is expected at:

```text
J:\carla-sdk          (Windows)
~/carla-sdk                    (Linux)
```

## C++ SDK Smoke Test

Before wiring JavaCPP, the copied SDK was validated with a small C++ program named `test_carla.cpp`:

```cpp
#include <iostream>
#include <carla/client/Client.h>

int main() {
    try {
        carla::client::Client client("localhost", 2000);
        client.SetTimeout(std::chrono::seconds(5));

        auto world = client.GetWorld();

        std::cout << "Connected!" << std::endl;
        std::cout << world.GetMap()->GetName() << std::endl;
    } catch (const std::exception &e) {
        std::cerr << e.what() << std::endl;
    }

    return 0;
}
```

The manual compile command used for that validation was:

```bat
cl /EHsc /MD ^
 /I"C:\Users\vboxuser\Documents\carla-sdk\include" ^
 test_carla.cpp ^
 /link ^
 /LIBPATH:"C:\Users\vboxuser\Documents\carla-sdk\lib" ^
 carla_client.lib ^
 rpc.lib ^
 Recast.lib ^
 Detour.lib ^
 DetourCrowd.lib ^
 DetourTileCache.lib ^
 DebugUtils.lib ^
 libboost_filesystem-vc143-mt-x64-1_84.lib ^
 libboost_system-vc143-mt-x64-1_84.lib ^
 shlwapi.lib ^
 ws2_32.lib ^
 iphlpapi.lib
```

This proved that the CARLA C++ client could connect to a running simulator before adding the JavaCPP bridge.

## Build

Use JavaCPP `1.5.10`, pinned in `pom.xml`.

There is one script per operating system. Both of them set up the
toolchain, run the native build and publish the JARs into `jars/`, so
there is no manual copy step between the build and the commit.

Windows:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build-javacpp.ps1
```

Linux:

```bash
bash scripts/build-javacpp.sh
```

What the scripts take care of:

| Step | Windows (`build-javacpp.ps1`) | Linux (`build-javacpp.sh`) |
|---|---|---|
| Visual Studio environment | runs `VsDevCmd.bat -arch=x64 -host_arch=x64` | not needed |
| CARLA SDK | `J:\carla-sdk` (`-SdkDir`) | `$HOME/carla-sdk` (`CARLA_SDK`), reassembled from `CARLA_SOURCE` |
| JDK | `JAVA_HOME` or the first JDK 17 in `~/.jdks` (`-JavaHome`) | `JAVA_HOME` or the first JDK 17 in the usual places |
| Maven | `mvn` on the PATH (`-Maven`) | `mvn` on the PATH |
| Build | `mvn -Pnative clean package` | `mvn -Pnative clean package` |
| Publish | copies the JARs into `jars/` | copies the JARs into `jars/` |

The version is read from the `pom.xml` by both scripts, and the
platform classifier is derived from the host OS — a Linux build can
never be published as a Windows artifact.

Successful output creates:

```text
target/carla-simulator-javacpp-VERSION.jar
target/carla-simulator-javacpp-VERSION-{windows,linux}-x86_64.jar
target/carla-simulator-javacpp-VERSION-sources.jar
target/carla-simulator-javacpp-VERSION-javadoc.jar
```

The first JAR contains the Java classes, the second one the native
library (`jniCarlaNative.dll` or `libjniCarlaNative.so`).

## Releasing to Maven Central

The native artifacts have to be built once per operating system, and
both builds land in the same `jars/` directory. The commit is the only
thing that travels between the two machines:

```text
Windows: scripts/build-javacpp.ps1  ->  jars/*-windows-x86_64.jar  ->  git commit + push
Linux:   scripts/build-javacpp.sh    ->  jars/*-linux-x86_64.jar    ->  git commit + push
Either:  scripts/build-centralbundle.sh -> target/central-bundle-VERSION.zip
```

`scripts/build-centralbundle.sh` stages the JARs, the POM, the GPG
signatures and the MD5/SHA1/SHA256/SHA512 checksums in the layout that
[Central](https://central.sonatype.com/) expects, and refuses to build
the bundle when an artifact of the set is missing.

## Install Locally

After every API or native bridge change, install the JARs into the
local Maven repository:

```powershell
.\scripts\install-local-artifacts.ps1
```

This installs:

```text
io.github.guilherme-alves-silve:carla-simulator-javacpp:VERSION
io.github.guilherme-alves-silve:carla-simulator-javacpp:VERSION:windows-x86_64
```

## Main Project Dependency

In another Maven project, use:

```xml
<dependency>
    <groupId>io.github.guilherme-alves-silve</groupId>
    <artifactId>carla-simulator-javacpp</artifactId>
    <version>0.3.0</version>
</dependency>
<dependency>
    <groupId>io.github.guilherme-alves-silve</groupId>
    <artifactId>carla-simulator-javacpp</artifactId>
    <version>0.3.0</version>
    <classifier>windows-x86_64</classifier>
</dependency>
```

## Run Examples

Start CARLA first, then run one of:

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
```

`CarlaCameraViewer` uses map spawn points and `trySpawnVehicle`, then attaches an RGB camera behind the vehicle for manual driving.

Recorder examples mirror CARLA's Python recorder scripts: start recording, replay a file, inspect file info, list collisions, and list blocked actors.

These files live under `src/main/java/org/carla/javacpp/examples/java`, next to the API they use, and are excluded from the sources JAR published to Maven Central.

The original Python examples copied from CARLA are stored in:

```text
src/main/java/org/carla/javacpp/examples/python/original
```

Only a small cross-reference docstring was added to each copied Python file:

```python
"""
Java alternative: ExampleName.java
"""
```

Each Java alternative starts with:

```java
/** Based on the Python example: file_name.py */
```

The copied Python examples come from CARLA 0.9.16:

```text
https://github.com/carla-simulator/carla/tree/0.9.16/PythonAPI/examples
```

They are covered by CARLA's MIT License. Keep the original copyright headers in those files and keep [../THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md) with the repository.

## Tests

Run unit tests:

```powershell
mvn test
```

Run integration tests only when the CARLA simulator is already running:

```powershell
mvn -Pintegration-tests verify
```

The integration tests expect a simulator on `localhost:2000`. The native
one on the host does it; so does the official image:

```bash
docker run -d --name carla \
    -e XDG_RUNTIME_DIR=/tmp --shm-size=8g \
    -p 2000:2000 -p 2001:2001 -p 2002:2002 \
    carlasim/carla:0.9.16 \
    /bin/bash CarlaUE4.sh -RenderOffScreen -nosound -quality-level=Low
```

Two parts of that command are not optional. `XDG_RUNTIME_DIR` is the
runtime directory of the sound system: without it the server exits with
`error: XDG_RUNTIME_DIR not set in the environment`. And the command of
the image alone (`/bin/bash CarlaUE4.sh`, with no argument) is not
enough: the renderer needs `-RenderOffScreen` in a container, and
`-nosound` keeps the sound system out of the way.

The integration tests live under:

```text
src/integration-test/java
```

### Tests with Testcontainers

The tests that need no simulator on the host live with the unit tests,
under:

```text
src/test/java
```

They start the official CARLA image as a container with Testcontainers
and talk to it through the mapped port:

```powershell
mvn -Pnative test
```

- The image is `carlasim/carla:0.9.16`, the version the project
  targets. It is pulled on the first run (about 8.6 GB) and reused
  afterwards.
- The simulator renders with the GPU: the container is started with the
  `nvidia` runtime when the Docker daemon has it. Otherwise it renders
  with the software Vulkan of the image, which is slower but works. Use
  `-Dcarla.container.runtime=<runtime>` to force a runtime, or an empty
  value to use the default runtime of the daemon.
- `-Dcarla.container.image=<image>` changes the image.
- Without Docker the tests are skipped instead of failing: the class is
  gated by JUnit assumptions, one for the Docker daemon and one for the
  native library of the platform (built by the `native` profile).

The server of the image renders offscreen, so the container is started
with `-RenderOffScreen` and without sound.

The client of CARLA always looks for the streaming server on the port
2001 of the host (and the second client on the port 2002), whatever the
port of the RPC is, and the world is delivered through that connection.
The container therefore publishes the two ports of the streaming on the
same numbers of the host, and they have to be free. The RPC keeps a
random port.

The port is open a little before the RPC server answers, so the wait
strategy probes the server with the CARLA client itself, with a timeout
of fifteen minutes. The first frame of the server takes a while to be
rendered when it has no GPU, so the client of the tests waits two
minutes for the world.

## Directly Included CARLA Headers

The bridge directly includes only:

```text
carla/Memory.h
carla/client/Actor.h
carla/client/ActorList.h
carla/client/ActorBlueprint.h
carla/client/BlueprintLibrary.h
carla/client/Client.h
carla/client/Map.h
carla/client/Sensor.h
carla/client/Vehicle.h
carla/client/World.h
carla/geom/Location.h
carla/geom/Rotation.h
carla/geom/Transform.h
carla/rpc/ActorId.h
carla/rpc/VehicleControl.h
carla/sensor/SensorData.h
carla/sensor/data/CollisionEvent.h
carla/sensor/data/Image.h
carla/sensor/data/LidarMeasurement.h
boost/shared_ptr.hpp
```

The full `carla-sdk/include` directory is still required because those headers include many transitive dependencies.
