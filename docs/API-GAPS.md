# API gaps

The Java facade mirrors the Python client of CARLA 0.9.16, so the
reference for "what should exist" is:

- the Python stub of the 0.9.16 release,
  `PythonAPI/carla/source/carla/libcarla.pyi` in the CARLA sources;
- the C++ SDK headers, `carla-sdk/include/carla/client/*.h`.

This page lists what is still missing, so the next increments have a
map. Everything marked as bound is covered by a test.

## Bound so far

| Area | What is bound |
| --- | --- |
| `Client` | connection, timeout, `getWorld`, `loadWorld`, the recorder and the replayer, the available maps, the versions of the client and of the server |
| `World` | map, blueprint library, actors, spawn points, settings, `tick`, weather, the pedestrian seed, the spawn of actors, vehicles, walkers, cameras, collision sensors and lidars, the spectator, the lookup of an actor by id, the walker controller |
| `Actor` | id, type id, transform, location, velocity, angular velocity, acceleration, the physics switch, the alive/dormant/active states, the destruction, the parent, the vehicle and the walker controls |
| `Vehicle` | `applyControl`, `setAutopilot` |
| `Walker` | `applyControl`, `getWalkerControl`, the AI controller |
| `Map` | name, waypoints, the topology, the generated waypoints |
| `Waypoint` | ids, distance, transform, junction flag, lane width, next, previous, left, right |
| `Topology` | the segments of the road network |
| Sensors | RGB camera, collision sensor, LIDAR, with their listeners |
| Debug | the debug helper of the world: points, lines, arrows and strings of text drawn in the world of the simulator |
| Value types | `Location`, `Rotation`, `Transform`, `Vector3D`, `VehicleControl`, `WalkerControl`, `WorldSettings`, `WeatherParameters`, `LidarSensorOptions`, `Color` |

## Still missing

### World

| Python | C++ | Notes |
| --- | --- | --- |
| `get_snapshot()` | `GetSnapshot()` | The frame of the simulation: the actors, their transforms and the timestamp. It is the value the tick listeners receive, so it comes with them. |
| `on_tick(cb)` / `remove_on_tick(id)` | `OnTick()` / `RemoveOnTick()` | The tick listeners. They need a callback from the native thread to the Java one. |
| `wait_for_tick(seconds)` | `WaitForTick()` | `tick()` covers it partially: it waits for the next frame and returns its id. |
| `get_traffic_light(landmark)` | `GetTrafficLight()` | Needs the `Landmark` type. |
| `get_traffic_sign(landmark)` | `GetTrafficSign()` | Needs the `Landmark` type. |
| `get_traffic_lights_from_waypoint()` | `GetTrafficLightsFromWaypoint()` | Needs the traffic light actor type. |
| `get_traffic_lights_in_junction(id)` | `GetTrafficLightsInJunction()` | Needs the traffic light actor type. |
| `reset_all_traffic_lights()` | `ResetAllTrafficLights()` | Straightforward. |
| `freeze_all_traffic_lights(flag)` | `FreezeAllTrafficLights()` | Straightforward. |
| `get_vehicles_light_states()` | `GetVehiclesLightStates()` | Needs the light state type. |
| `get_lightmanager()` | `GetLightManager()` | The light manager of the server. |
| `get_level_bbs(tag)` | `GetLevelBBs()` | The bounding boxes of the level. |
| `get_environment_objects()` | `GetEnvironmentObjects()` | The environment objects of the map. |
| `enable_environment_objects(ids, flag)` | `EnableEnvironmentObjects()` | Needs the environment object type. |
| `project_point()` / `ground_projection()` | `ProjectPoint()` / `GroundProjection()` | The projection of a world point onto the road network. |
| `cast_ray()` | `CastRay()` | The ray casting of the map. |
| `load_map_layer()` / `unload_map_layer()` | `LoadLevelLayer()` | The layers of the large maps. |
| `apply_color_texture_to_object()` | `ApplyColorTextureToObject()` | The debug textures of the map objects. |

### Actor

| Python | C++ | Notes |
| --- | --- | --- |
| `bounding_box` | `GetBoundingBox()` | Needs the `BoundingBox` value type. |
| `actor_state` | `GetActorState()` | Needs the actor state type. |
| `attributes` / `get_attribute()` / `set_attribute()` / `remove_attribute()` | `GetActorState()` | The attributes of the actor, the ones a blueprint defines. |
| `get_role_name()` / `set_role_name()` | — | The role name the server uses for the traffic manager. |
| `enable_constant_velocity()` / `disable_constant_velocity()` | `EnableConstantVelocity()` | The kinematic mode of an actor. |
| `set_target_velocity()` / `set_target_angular_velocity()` | `SetTargetVelocity()` | The velocity the traffic manager aims at. |
| `add_impulse()` / `add_force()` | `AddImpulse()` / `AddForce()` | The physics impulses. |
| `add_angular_impulse()` / `add_torque()` | `AddAngularImpulse()` / `AddTorque()` | The physics torques. |
| `set_enable_gravity()` | `SetEnableGravity()` | The gravity of an actor. |
| `get_traffic_light()` / `get_traffic_light_state()` / `set_traffic_light_state()` | — | The traffic light of an actor. |
| `semantic_tags` | — | The semantic tags of the OpenDRIVE scene. |

### Debug helper

| Python | C++ | Notes |
| --- | --- | --- |
| `draw_hud_point()` / `draw_hud_line()` / `draw_hud_arrow()` / `draw_hud_box()` | `DrawHUDPoint()` / `DrawHUDLine()` / `DrawHUDArrow()` / `DrawHUDBox()` | The HUD variants are anchored to the screen of the simulator instead of the world. |
| `draw_box()` | `DrawBox()` | Needs the `BoundingBox` value type. |

### Gotchas of the bound API

Two rules of the server are easy to trip over, and both cost a
`CarlaException` or a silent no-op:

- **The walker AI controller needs its parent.** The controller is
  created with the walker it drives as its parent:
  `world.spawnWalkerController(blueprint, transform, walker)`. A
  controller without a parent is created all the same, but the server
  refuses to start it: `Actor 27 (controller.ai.walker): not attached
  to walker`. This is the same contract as the Python client, where
  the controller is spawned with `attach_to=walker`.
- **The speed and the target come after `start()`.** The walker only
  joins the navigation mesh when the controller starts, so
  `setMaxSpeed()` and `goToLocation()` before `start()` are ignored by
  the server (it logs `NAV: failed to set max speed`). The canonical
  order is `start()`, then `goToLocation()`, then `setMaxSpeed()`.

The spectator is a regular actor of the world, registered under the
type id `spectator`. The server assigns its id, so it is not always
`0`: in CARLA 0.9.16 a fresh town gives it the first free id, `1`.

**The debug shapes live on the server.** `DebugHelper.drawPoint()`,
`drawLine()`, `drawArrow()` and `drawString()` send the shape to the
server, which draws it in the world: it shows up in the window of the
simulator and never in the images of the sensors. Two defaults are
worth knowing: a negative life time (the default) keeps the shape on the
server forever, and a persistent shape survives the end of its life
time. Clear the shapes with `clearDebugShapes()` and
`clearDebugStrings()` when a run starts, or the shapes of the previous
run stay on the screen.

### Vehicle

| Python | C++ | Notes |
| --- | --- | --- |
| `get_control()` | `GetControl()` | The last control applied, the walker equivalent already exists. |
| `get_light_state()` / `set_light_state()` | `GetLightState()` / `SetLightState()` | Needs the light state type. |
| `get_physics_control()` / `apply_physics_control()` | `GetPhysicsControl()` | The physics of the vehicle: the wheels, the gears. |
| `get_speed_limit()` | `GetSpeedLimit()` | The speed limit of the road the vehicle is on. |
| `is_at_traffic_light()` / `get_traffic_light()` / `get_traffic_light_state()` | `IsAtTrafficLight()` | The traffic light ahead of the vehicle. |
| `open_door()` / `close_door()` | `OpenDoor()` | Needs the door enumeration. |
| `get_wheel_steer_angle()` / `set_wheel_steer_direction()` | `GetWheelSteerAngle()` | Needs the wheel location enumeration. |
| `apply_ackermann_control()` | `ApplyAckermannControl()` | The Ackermann control. |
| `get_failure_state()` | `GetFailureState()` | The failure state of the vehicle. |

### Walker

| Python | C++ | Notes |
| --- | --- | --- |
| `blend_pose()` / `show_pose()` / `hide_pose()` | `BlendPose()` | The animation of the pedestrian. |
| `get_bones()` / `set_bones()` | `GetBonesTransform()` | The skeleton of the pedestrian. |

### Client

| Python | C++ | Notes |
| --- | --- | --- |
| `reload_world()` | `ReloadWorld()` | Reloads the map, keeping or resetting the settings. |
| `load_world_if_different()` | `LoadWorldIfDifferent()` | Loads a map only when it is not the current one. |
| `get_required_files()` / `request_file()` / `set_files_base_folder()` | `GetRequiredFiles()` | The assets the map needs. |
| `apply_batch()` / `apply_batch_sync()` | `ApplyBatch()` | A batch of commands in a single round trip. |
| `get_trafficmanager()` | `GetInstanceTM()` | The traffic manager of the server. |

### Map

| Python | C++ | Notes |
| --- | --- | --- |
| `get_junction(waypoint)` | `GetJunction()` | The junction of a waypoint. |
| `get_junction_waypoints()` | `GetJunctionWaypoints()` | The pairs of waypoints of a junction. |
| `get_all_landmarks()` / `get_all_landmarks_from_id()` / `get_all_landmarks_of_type()` / `get_landmark_group()` | `GetAllLandmarks()` | The landmarks of the OpenDRIVE scene. |
| `get_all_road_marks()` / `get_road_marks_from_id()` / `get_all_road_marks_of_type()` | `GetAllRoadMarks()` | The road marks. |
| `get_crosswalks()` | `GetAllCrosswalkZones()` | The crosswalks of the map. |
| `calculate_crossed_lanes()` | `CalculateCrossedLanes()` | The lanes a segment of road crosses. |
| `get_waypoint_xodr()` | `GetWaypointXODR()` | The waypoint of an OpenDRIVE point. |

### ActorBlueprint and BlueprintLibrary

| Python | C++ | Notes |
| --- | --- | --- |
| `tags` / `has_tag()` / `match_tags()` | `GetTags()` / `ContainsTag()` | The tags of the blueprint. |
| `has_attribute()` / `get_attribute()` | `ContainsAttribute()` | The attributes of the blueprint, only `setAttribute` is bound. |
| `filter_by_attribute()` | `FilterByAttribute()` | The filter by attribute of the library. |
| `__len__` / `__getitem__` | `size()` / `at()` | The size and the indexed access of the library. |

## Types that come with them

The value types that the missing methods need, and that do not exist in
the Java facade yet: `Vector2D`, `BoundingBox`, `ActorState`,
`WorldSnapshot`, `Timestamp`, `ActorAttribute`, `Landmark`, `RoadMark`,
`Junction`, `LightState`, `VehicleLightState`, `VehiclePhysicsControl`,
`VehicleAckermannControl`, `WheelLocation`, `VehicleDoor`,
`MapLayer`, `EnvironmentObject`.
