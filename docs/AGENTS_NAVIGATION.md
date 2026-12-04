# GlobalRoutePlanner — Skeleton + Tests

Generated skeleton and test suite for the missing
`carla/agents/navigation/global_route_planner.py` port.

## Origin and license

The classes in this package are a **Java reimplementation** of the
algorithm in
[`carla/agents/navigation/global_route_planner.py`](https://github.com/carla-simulator/carla/blob/0.9.16/PythonAPI/carla/agents/navigation/global_route_planner.py)
from CARLA 0.9.16. The original Python code is:

> Copyright (c) 2017 Computer Vision Center (CVC) at the Universitat
> Autònoma de Barcelona (UAB). Licensed under the **MIT License**.

MIT is permissive, so a reimplementation is allowed provided the
notice travels with the work. Each file in
`org.carla.javacpp.agents.navigation` carries an attribution
header in its Javadoc pointing back to the reference. The
reimplementation itself is licensed under the **Apache License
2.0**, matching the rest of `carla-simulator-javacpp`.

The reimplementation is **not** a line-by-line translation — it
uses idiomatic Java (records, `AutoCloseable`, `java.util`
collections, a custom generic `RouteSearcher<N>` instead of an
external graph library) and intentionally simplifies the
turn-decision logic (no cross-product vector math, no
`_find_loose_ends`); the original Python file is 442 lines, the
Java reimplementation is ~210.

## Files

| File | Purpose | Where it goes in the project |
|------|---------|-------------------------------|
| `GlobalRoutePlanner.java` | Public facade — `traceRoute(Location, Location) → List<RouteEntry>` | `src/main/java/org/carla/javacpp/agents/navigation/` |
| `RouteSearcher.java` | Generic A* / Dijkstra (pure algorithm) | same package |
| `GlobalRoutePlannerTest.java` | Mockito-based unit tests for the facade | `src/test/java/org/carla/javacpp/agents/navigation/` |
| `RouteSearcherTest.java` | Pure-Java unit tests for the search algorithm | same package |

## How to drop them into `\path\carla-simulator-javacpp`

```powershell
# from the skeleton directory
$dst = "\path\carla-simulator-javacpp"
New-Item -ItemType Directory -Path "$dst\src\main\java\org\carla\javacpp\agents\navigation" -Force
New-Item -ItemType Directory -Path "$dst\src\test\java\org\carla\javacpp\agents\navigation" -Force

Copy-Item ".\GlobalRoutePlanner.java", ".\RouteSearcher.java" `
    -Destination "$dst\src\main\java\org\carla\javacpp\agents\navigation\"

Copy-Item ".\GlobalRoutePlannerTest.java", ".\RouteSearcherTest.java" `
    -Destination "$dst\src\test\java\org\carla\javacpp\agents\navigation\"
```

## What's empty (TODOs)

The user implements the bodies; this TDD-style scaffolding already
runs `mvn test` and reports which methods are missing.

### `RouteSearcher` (the pure algorithm)
- `aStar(start, goal, successors, edgeCost, heuristic)` — TODO
- `dijkstra(start, goal, successors, edgeCost)` — TODO

### `GlobalRoutePlanner` (the facade)
- constructor body — TODO: build internal road graph from
  `map.generateWaypoints(samplingResolution)`
- `traceRoute(Location, Location)` — TODO: end-to-end
- `close()` — TODO: release internal cache; **must not** close the
  borrowed `Map`
- `findClosestWaypoint(Location)` — TODO: delegate to
  `map.getWaypoint(location, /* projectToRoad */ true)`
- `successorEntries(Waypoint)` — TODO: enumerate forward / left /
  right neighbors, classify each
- `classifyManeuver(Waypoint, Waypoint)` — TODO: implement the
  decision tree (VOID / junction / LANEFOLLOW / CHANGELANE*)

## Test results matrix (before vs. after implementation)

| Test class / group | # tests | Before impl | After impl |
|--------------------|---------|-------------|------------|
| `GlobalRoutePlannerTest.ConstructorTests`        | 6 | ✅ pass | ✅ pass |
| `GlobalRoutePlannerTest.CloseTests`              | 2 | ✅ pass | ✅ pass |
| `GlobalRoutePlannerTest.TraceRouteTests` (null checks) | 2 | ✅ pass | ✅ pass |
| `GlobalRoutePlannerTest.FindClosestWaypointTests`     | 2 | ❌ TODO | ✅ pass |
| `GlobalRoutePlannerTest.SuccessorEntriesTests`        | 3 | ❌ TODO | ✅ pass |
| `GlobalRoutePlannerTest.TraceRouteEndToEndTests`     | 1 | ❌ TODO | ✅ pass |
| `GlobalRoutePlannerTest.ClassifyManeuverTests`        | 6 | ❌ TODO | ✅ pass |
| `RouteEntryTest.ConstructorTests`                     | 3 | ✅ pass | ✅ pass |
| `RouteEntryTest.RecordContractTests`                  | 2 | ✅ pass | ✅ pass |
| `RouteSearcherTest.AStarTests`                        | 7 | ❌ TODO | ✅ pass |
| `RouteSearcherTest.DijkstraTests`                     | 3 | ❌ TODO | ✅ pass |
| `RouteSearcherTest.ConsistencyTests` (parameterized)  | 6 | ❌ TODO | ✅ pass |
| `RouteSearcherTest.RegressionTests`                   | 1 | ✅ pass | ✅ pass |
| **Total**                                            | **44** | **16 pass** | **44 pass** |

So when you run `mvn test` right after dropping the files in,
you'll see **16 of 44 tests passing** (constructor validation,
`close()`, the `RouteEntry` record contract, null checks, and the
`SearchResult.empty()` regression), and the other **28 failing with
`UnsupportedOperationException("TODO: ...")`** — exactly the TDD
to-do list.

## Build configuration note

The skeleton also adds the test dependencies to `pom.xml` that the
existing tests already needed (the prior `pom.xml` only declared
`junit-jupiter`):

```xml
<mockito.version>5.21.0</mockito.version>
<assertj.version>3.27.7</assertj.version>

<dependency>
    <groupId>org.mockito</groupId>
    <artifactId>mockito-core</artifactId>
    <version>${mockito.version}</version>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.mockito</groupId>
    <artifactId>mockito-junit-jupiter</artifactId>
    <version>${mockito.version}</version>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.assertj</groupId>
    <artifactId>assertj-core</artifactId>
    <version>${assertj.version}</version>
    <scope>test</scope>
</dependency>
```

Mockito 5.21 supports mocking `final` classes (it bundles the
inline mock-maker), which is required for the `Map` and
`Waypoint` mocks in the test suite.

## Design notes

- **`RouteSearcher<N>` is generic over the node type** so it can be
  unit tested on a synthetic graph (`Node(id)` records) without any
  CARLA types involved. The facade passes `RouteEntry` records (each
  wrapping a `Waypoint`) as the node type.
- **The `Map` is borrowed**, not owned. `close()` on the planner
  must not propagate to the `Map` — there's a test for that.
- **`RouteEntry` is a Java record** with compact-constructor
  null-checks. This gives `equals`/`hashCode`/`toString` for free
  and is convenient in tests.
- **`RoadOption` is a nested enum** (not top-level) so callers use
  `GlobalRoutePlanner.RoadOption.LEFT`, mirroring the Python
  `carla.RoadOption` import path.

## What comes after the body is implemented

A natural next step is the `BasicAgent` Java port
(~500-700 lines) that consumes `List<RouteEntry>` and produces
`VehicleControl` per step. That gives you a non-RL baseline to
compare against your Rainbow in CARLA Part 3.
