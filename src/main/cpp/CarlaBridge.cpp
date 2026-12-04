/// @file CarlaBridge.cpp
/// @brief Implementation of the CARLA C++ client bridge.
///
/// The file is organized in three logical sections:
///   1. Marshalling helpers (anonymous namespace) that convert
///      between the plain-old-data value types declared in
///      @ref CarlaBridge.h and the corresponding CARLA types.
///   2. Handle implementations, one method at a time, that
///      forward each call to the underlying CARLA object.
///   3. Top-level `Delete*Handle` free functions, one per handle
///      type, used by the Java side to release native resources.
///
/// The Doxygen documentation for the public API lives on the
/// declarations in @ref CarlaBridge.h.

#include "CarlaBridge.h"

#include <chrono>
#include <cstring>
#include <stdexcept>
#include <string>

#include <carla/client/Actor.h>
#include <carla/client/ActorList.h>
#include <carla/client/ActorBlueprint.h>
#include <carla/client/BlueprintLibrary.h>
#include <carla/client/Client.h>
#include <carla/client/DebugHelper.h>
#include <carla/client/Map.h>
#include <carla/client/Sensor.h>
#include <carla/client/Vehicle.h>
#include <carla/client/Walker.h>
#include <carla/client/WalkerAIController.h>
#include <carla/client/Waypoint.h>
#include <carla/client/World.h>
#include <carla/geom/Location.h>
#include <carla/geom/Rotation.h>
#include <carla/geom/Transform.h>
#include <carla/geom/Vector3D.h>
#include <carla/rpc/ActorId.h>
#include <carla/rpc/EpisodeSettings.h>
#include <carla/rpc/VehicleControl.h>
#include <carla/rpc/WalkerControl.h>
#include <carla/rpc/WeatherParameters.h>
#include <carla/sensor/SensorData.h>
#include <carla/sensor/data/CollisionEvent.h>
#include <carla/sensor/data/Color.h>
#include <carla/sensor/data/Image.h>
#include <carla/sensor/data/LidarMeasurement.h>
#include <carla/sensor/data/DVSEventArray.h>
#include <carla/sensor/data/GnssMeasurement.h>
#include <carla/sensor/data/LaneInvasionEvent.h>
#include <carla/sensor/data/RadarMeasurement.h>

#include <algorithm>
#include <boost/shared_ptr.hpp>

namespace carlajava {
namespace {

carla::geom::Transform ToCarlaTransform(const TransformValue &value) {
  return carla::geom::Transform(
      carla::geom::Location(
          static_cast<float>(value.location.x),
          static_cast<float>(value.location.y),
          static_cast<float>(value.location.z)),
      carla::geom::Rotation(
          static_cast<float>(value.rotation.pitch),
          static_cast<float>(value.rotation.yaw),
          static_cast<float>(value.rotation.roll)));
}

carla::geom::Location ToCarlaLocation(const LocationValue &value) {
  return carla::geom::Location(
      static_cast<float>(value.x),
      static_cast<float>(value.y),
      static_cast<float>(value.z));
}

carla::sensor::data::Color ToCarlaColor(int r, int g, int b) {
  return carla::sensor::data::Color(
      static_cast<uint8_t>(std::clamp(r, 0, 255)),
      static_cast<uint8_t>(std::clamp(g, 0, 255)),
      static_cast<uint8_t>(std::clamp(b, 0, 255)));
}

TransformValue FromCarlaTransform(const carla::geom::Transform &transform) {
  TransformValue value{};
  value.location.x = transform.location.x;
  value.location.y = transform.location.y;
  value.location.z = transform.location.z;
  value.rotation.pitch = transform.rotation.pitch;
  value.rotation.yaw = transform.rotation.yaw;
  value.rotation.roll = transform.rotation.roll;
  return value;
}

Vector3DValue FromCarlaVector(const carla::geom::Vector3D &vector) {
  Vector3DValue value{};
  value.x = vector.x;
  value.y = vector.y;
  value.z = vector.z;
  return value;
}

WorldSettingsValue FromCarlaSettings(const carla::rpc::EpisodeSettings &settings) {
  WorldSettingsValue value{};
  value.synchronous_mode = settings.synchronous_mode;
  value.no_rendering_mode = settings.no_rendering_mode;
  value.has_fixed_delta_seconds = static_cast<bool>(settings.fixed_delta_seconds);
  value.fixed_delta_seconds = settings.fixed_delta_seconds ? *settings.fixed_delta_seconds : 0.0;
  return value;
}

carla::rpc::EpisodeSettings ToCarlaSettings(const WorldSettingsValue &value) {
  carla::rpc::EpisodeSettings settings;
  settings.synchronous_mode = value.synchronous_mode;
  settings.no_rendering_mode = value.no_rendering_mode;
  if (value.has_fixed_delta_seconds && value.fixed_delta_seconds > 0.0) {
    settings.fixed_delta_seconds = value.fixed_delta_seconds;
  } else {
    settings.fixed_delta_seconds = boost::optional<double>{};
  }
  return settings;
}

WeatherParametersValue FromCarlaWeather(const carla::rpc::WeatherParameters &weather) {
  WeatherParametersValue value{};
  value.cloudiness = weather.cloudiness;
  value.precipitation = weather.precipitation;
  value.precipitation_deposits = weather.precipitation_deposits;
  value.wind_intensity = weather.wind_intensity;
  value.sun_azimuth_angle = weather.sun_azimuth_angle;
  value.sun_altitude_angle = weather.sun_altitude_angle;
  value.fog_density = weather.fog_density;
  value.fog_distance = weather.fog_distance;
  value.fog_falloff = weather.fog_falloff;
  value.wetness = weather.wetness;
  value.scattering_intensity = weather.scattering_intensity;
  value.mie_scattering_scale = weather.mie_scattering_scale;
  value.rayleigh_scattering_scale = weather.rayleigh_scattering_scale;
  value.dust_storm = weather.dust_storm;
  return value;
}

carla::rpc::WeatherParameters ToCarlaWeather(const WeatherParametersValue &value) {
  return carla::rpc::WeatherParameters(
      value.cloudiness,
      value.precipitation,
      value.precipitation_deposits,
      value.wind_intensity,
      value.sun_azimuth_angle,
      value.sun_altitude_angle,
      value.fog_density,
      value.fog_distance,
      value.fog_falloff,
      value.wetness,
      value.scattering_intensity,
      value.mie_scattering_scale,
      value.rayleigh_scattering_scale,
      value.dust_storm);
}

carla::client::ActorBlueprint GetFirstBlueprint(const carla::client::World &world,
                                                const std::string &id) {
  auto library = world.GetBlueprintLibrary();
  auto blueprints = library->Filter(id);
  if (blueprints->empty()) {
    throw std::runtime_error("CARLA blueprint not found: " + id);
  }
  return (*blueprints)[0];
}

} // namespace

ClientHandle::ClientHandle(const std::string &host, uint16_t port)
    : client_(std::make_unique<carla::client::Client>(host, port)) {}

ClientHandle::~ClientHandle() = default;

void ClientHandle::SetTimeoutMillis(long long timeout_millis) {
  client_->SetTimeout(std::chrono::milliseconds(timeout_millis));
}

WorldHandle *ClientHandle::GetWorld() const {
  return new WorldHandle(client_->GetWorld());
}

WorldHandle *ClientHandle::LoadWorld(const std::string &map_name) const {
  return new WorldHandle(client_->LoadWorld(map_name));
}

std::string ClientHandle::StartRecorder(const std::string &name, bool additional_data) const {
  return client_->StartRecorder(name, additional_data);
}

void ClientHandle::StopRecorder() const {
  client_->StopRecorder();
}

std::string ClientHandle::ShowRecorderFileInfo(const std::string &name, bool show_all) const {
  return client_->ShowRecorderFileInfo(name, show_all);
}

std::string ClientHandle::ShowRecorderCollisions(const std::string &name,
                                                 char type1,
                                                 char type2) const {
  return client_->ShowRecorderCollisions(name, type1, type2);
}

std::string ClientHandle::ShowRecorderActorsBlocked(const std::string &name,
                                                    double min_time,
                                                    double min_distance) const {
  return client_->ShowRecorderActorsBlocked(name, min_time, min_distance);
}

std::string ClientHandle::ReplayFile(const std::string &name,
                                     double start,
                                     double duration,
                                     uint32_t follow_id,
                                     bool replay_sensors,
                                     const TransformValue &offset) const {
  return client_->ReplayFile(
      name,
      start,
      duration,
      follow_id,
      replay_sensors,
      ToCarlaTransform(offset));
}

void ClientHandle::StopReplayer(bool keep_actors) const {
  client_->StopReplayer(keep_actors);
}

void ClientHandle::SetReplayerTimeFactor(double time_factor) const {
  client_->SetReplayerTimeFactor(time_factor);
}

void ClientHandle::SetReplayerIgnoreHero(bool ignore_hero) const {
  client_->SetReplayerIgnoreHero(ignore_hero);
}

void ClientHandle::SetReplayerIgnoreSpectator(bool ignore_spectator) const {
  client_->SetReplayerIgnoreSpectator(ignore_spectator);
}

StringListHandle *ClientHandle::GetAvailableMaps() const {
  return new StringListHandle(client_->GetAvailableMaps());
}

std::string ClientHandle::GetServerVersion() const {
  return client_->GetServerVersion();
}

std::string ClientHandle::GetClientVersion() const {
  return client_->GetClientVersion();
}

WorldHandle::WorldHandle(carla::client::World world)
    : world_(std::make_unique<carla::client::World>(std::move(world))) {}

WorldHandle::~WorldHandle() = default;

std::string WorldHandle::GetMapName() const {
  return world_->GetMap()->GetName();
}

MapHandle *WorldHandle::GetMap() const {
  return new MapHandle(world_->GetMap());
}

BlueprintLibraryHandle *WorldHandle::GetBlueprintLibrary() const {
  return new BlueprintLibraryHandle(world_->GetBlueprintLibrary());
}

ActorListHandle *WorldHandle::GetActors() const {
  // The list returned by the client is owned by a temporary shared pointer:
  // it has to be kept alive while it is walked, or the loop reads freed
  // memory and the snapshot comes back empty.
  const auto actor_list = world_->GetActors();
  std::vector<carla::SharedPtr<carla::client::Actor>> actors;
  if (actor_list) {
    actors.reserve(actor_list->size());
    for (const auto &actor : *actor_list) {
      actors.push_back(actor);
    }
  }
  return new ActorListHandle(std::move(actors));
}

TransformListHandle *WorldHandle::GetSpawnPoints() const {
  std::vector<TransformValue> transforms;
  const auto &spawn_points = world_->GetMap()->GetRecommendedSpawnPoints();
  transforms.reserve(spawn_points.size());
  for (const auto &spawn_point : spawn_points) {
    transforms.push_back(FromCarlaTransform(spawn_point));
  }
  return new TransformListHandle(std::move(transforms));
}

ActorHandle *WorldHandle::GetSpectator() const {
  auto spectator = world_->GetSpectator();
  if (!spectator) {
    return nullptr;
  }
  return new ActorHandle(std::move(spectator));
}

ActorHandle *WorldHandle::GetActor(uint64_t actor_id) const {
  auto actor = world_->GetActor(carla::rpc::ActorId(actor_id));
  if (!actor) {
    return nullptr;
  }
  return new ActorHandle(std::move(actor));
}

DebugHelperHandle *WorldHandle::MakeDebugHelper() const {
  return new DebugHelperHandle(world_->MakeDebugHelper());
}

WorldSettingsValue WorldHandle::GetSettings() const {
  return FromCarlaSettings(world_->GetSettings());
}

uint64_t WorldHandle::ApplySettings(const WorldSettingsValue &settings,
                                    long long timeout_millis) const {
  return world_->ApplySettings(
      ToCarlaSettings(settings),
      std::chrono::milliseconds(timeout_millis));
}

uint64_t WorldHandle::Tick(long long timeout_millis) const {
  return world_->Tick(std::chrono::milliseconds(timeout_millis));
}

WeatherParametersValue WorldHandle::GetWeather() const {
  return FromCarlaWeather(world_->GetWeather());
}

void WorldHandle::SetWeather(const WeatherParametersValue &weather) const {
  world_->SetWeather(ToCarlaWeather(weather));
}

  RandomLocationValue WorldHandle::GetRandomLocationFromNavigation() const {
  RandomLocationValue value{};
  const auto location = world_->GetRandomLocationFromNavigation();
  if (location) {
    value.found = true;
    value.x = location->x;
    value.y = location->y;
    value.z = location->z;
  }
  return value;
}

void WorldHandle::SetPedestriansCrossFactor(float percentage) const {
  world_->SetPedestriansCrossFactor(percentage);
}

void WorldHandle::SetPedestriansSeed(uint32_t seed) const {
  world_->SetPedestriansSeed(seed);
}

ActorHandle *WorldHandle::SpawnActor(const BlueprintHandle &blueprint,
                                     const TransformValue &transform) const {
  auto actor = world_->SpawnActor(blueprint.Get(), ToCarlaTransform(transform));
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty actor handle");
  }
  return new ActorHandle(actor);
}

ActorHandle *WorldHandle::TrySpawnActor(const BlueprintHandle &blueprint,
                                        const TransformValue &transform) const {
  auto actor = world_->TrySpawnActor(blueprint.Get(), ToCarlaTransform(transform));
  if (!actor) {
    return nullptr;
  }
  return new ActorHandle(actor);
}

ActorHandle *WorldHandle::SpawnActorWithParent(const BlueprintHandle &blueprint,
                                               const TransformValue &transform,
                                               const ActorHandle &parent) const {
  auto actor = world_->SpawnActor(
      blueprint.Get(),
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty actor handle");
  }
  return new ActorHandle(actor);
}

ActorHandle *WorldHandle::TrySpawnActorWithParent(const BlueprintHandle &blueprint,
                                                  const TransformValue &transform,
                                                  const ActorHandle &parent) const {
  auto actor = world_->TrySpawnActor(
      blueprint.Get(),
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    return nullptr;
  }
  return new ActorHandle(actor);
}

CameraSensorHandle *WorldHandle::SpawnRgbCamera(const ActorHandle &parent,
                                                const TransformValue &transform,
                                                int width,
                                                int height,
                                                double fov) const {
  return SpawnCamera(parent, transform, "sensor.camera.rgb", width, height, fov);
}

CameraSensorHandle *WorldHandle::SpawnCamera(const ActorHandle &parent,
                                              const TransformValue &transform,
                                              const std::string &blueprint_id,
                                              int width,
                                              int height,
                                              double fov) const {
  auto camera_blueprint = GetFirstBlueprint(*world_, blueprint_id);
  camera_blueprint.SetAttribute("image_size_x", std::to_string(width));
  camera_blueprint.SetAttribute("image_size_y", std::to_string(height));
  camera_blueprint.SetAttribute("fov", std::to_string(fov));

  auto actor = world_->SpawnActor(
      camera_blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty camera sensor handle");
  }
  return new CameraSensorHandle(actor);
}

CollisionSensorHandle *WorldHandle::SpawnCollisionSensor(const ActorHandle &parent,
                                                         const TransformValue &transform) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.other.collision");
  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty collision sensor handle");
  }
  return new CollisionSensorHandle(actor);
}

LidarSensorHandle *WorldHandle::SpawnLidar(const ActorHandle &parent,
                                           const TransformValue &transform,
                                           int channels,
                                           double range,
                                           int points_per_second,
                                           double rotation_frequency,
                                           double upper_fov,
                                           double lower_fov) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.lidar.ray_cast");
  blueprint.SetAttribute("channels", std::to_string(channels));
  blueprint.SetAttribute("range", std::to_string(range));
  blueprint.SetAttribute("points_per_second", std::to_string(points_per_second));
  blueprint.SetAttribute("rotation_frequency", std::to_string(rotation_frequency));
  blueprint.SetAttribute("upper_fov", std::to_string(upper_fov));
  blueprint.SetAttribute("lower_fov", std::to_string(lower_fov));

  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty lidar sensor handle");
  }
  return new LidarSensorHandle(actor);
}

OpticalFlowSensorHandle *WorldHandle::SpawnOpticalFlowCamera(const ActorHandle &parent,
                                                             const TransformValue &transform,
                                                             int width,
                                                             int height,
                                                             double fov) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.camera.optical_flow");
  blueprint.SetAttribute("image_size_x", std::to_string(width));
  blueprint.SetAttribute("image_size_y", std::to_string(height));
  blueprint.SetAttribute("fov", std::to_string(fov));

  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty optical flow sensor handle");
  }
  return new OpticalFlowSensorHandle(actor);
}

DvsSensorHandle *WorldHandle::SpawnDvsCamera(const ActorHandle &parent,
                                              const TransformValue &transform,
                                              int width,
                                              int height,
                                              double fov,
                                              float positive_threshold,
                                              float negative_threshold) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.camera.dvs");
  blueprint.SetAttribute("image_size_x", std::to_string(width));
  blueprint.SetAttribute("image_size_y", std::to_string(height));
  blueprint.SetAttribute("fov", std::to_string(fov));
  blueprint.SetAttribute("positive_threshold", std::to_string(positive_threshold));
  blueprint.SetAttribute("negative_threshold", std::to_string(negative_threshold));

  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty DVS sensor handle");
  }
  return new DvsSensorHandle(actor);
}

RadarSensorHandle *WorldHandle::SpawnRadar(const ActorHandle &parent,
                                            const TransformValue &transform,
                                            double horizontal_fov,
                                            double vertical_fov,
                                            double range,
                                            int points_per_second) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.other.radar");
  blueprint.SetAttribute("horizontal_fov", std::to_string(horizontal_fov));
  blueprint.SetAttribute("vertical_fov", std::to_string(vertical_fov));
  blueprint.SetAttribute("range", std::to_string(range));
  blueprint.SetAttribute("points_per_second", std::to_string(points_per_second));

  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty radar sensor handle");
  }
  return new RadarSensorHandle(actor);
}

GnssSensorHandle *WorldHandle::SpawnGnss(const ActorHandle &parent,
                                         const TransformValue &transform) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.other.gnss");

  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty GNSS sensor handle");
  }
  return new GnssSensorHandle(actor);
}

LaneInvasionSensorHandle *WorldHandle::SpawnLaneInvasionSensor(const ActorHandle &parent,
                                                               const TransformValue &transform) const {
  auto blueprint = GetFirstBlueprint(*world_, "sensor.other.lane_invasion");

  auto actor = world_->SpawnActor(
      blueprint,
      ToCarlaTransform(transform),
      parent.Get().get());
  if (!actor) {
    throw std::runtime_error("CARLA returned an empty lane invasion sensor handle");
  }
  return new LaneInvasionSensorHandle(actor);
}

DebugHelperHandle::DebugHelperHandle(carla::client::DebugHelper helper)
    : helper_(std::make_shared<carla::client::DebugHelper>(std::move(helper))) {}

DebugHelperHandle::~DebugHelperHandle() = default;

void DebugHelperHandle::DrawPoint(const LocationValue &location,
                                  float size,
                                  int r,
                                  int g,
                                  int b,
                                  float life_time,
                                  bool persistent_lines) {
  helper_->DrawPoint(ToCarlaLocation(location),
                     size,
                     ToCarlaColor(r, g, b),
                     life_time,
                     persistent_lines);
}

void DebugHelperHandle::DrawLine(const LocationValue &begin,
                                 const LocationValue &end,
                                 float thickness,
                                 int r,
                                 int g,
                                 int b,
                                 float life_time,
                                 bool persistent_lines) {
  helper_->DrawLine(ToCarlaLocation(begin),
                    ToCarlaLocation(end),
                    thickness,
                    ToCarlaColor(r, g, b),
                    life_time,
                    persistent_lines);
}

void DebugHelperHandle::DrawArrow(const LocationValue &begin,
                                  const LocationValue &end,
                                  float thickness,
                                  float arrow_size,
                                  int r,
                                  int g,
                                  int b,
                                  float life_time,
                                  bool persistent_lines) {
  helper_->DrawArrow(ToCarlaLocation(begin),
                     ToCarlaLocation(end),
                     thickness,
                     arrow_size,
                     ToCarlaColor(r, g, b),
                     life_time,
                     persistent_lines);
}

void DebugHelperHandle::DrawString(const LocationValue &location,
                                   const std::string &text,
                                   bool draw_shadow,
                                   int r,
                                   int g,
                                   int b,
                                   float life_time,
                                   bool persistent_lines) {
  helper_->DrawString(ToCarlaLocation(location),
                      text,
                      draw_shadow,
                      ToCarlaColor(r, g, b),
                      life_time,
                      persistent_lines);
}

void DebugHelperHandle::ClearDebugShape() {
  helper_->ClearDebugShape();
}

void DebugHelperHandle::ClearDebugString() {
  helper_->ClearDebugString();
}

MapHandle::MapHandle(carla::SharedPtr<carla::client::Map> map)
    : map_(std::move(map)) {}

MapHandle::~MapHandle() = default;

std::string MapHandle::GetName() const {
  return map_->GetName();
}

WaypointHandle *MapHandle::GetWaypoint(const LocationValue &location,
                                       bool project_to_road) const {
  auto waypoint = map_->GetWaypoint(ToCarlaLocation(location), project_to_road);
  if (!waypoint) {
    return nullptr;
  }
  return new WaypointHandle(waypoint);
}

WaypointListHandle *MapHandle::GenerateWaypoints(double distance) const {
  return new WaypointListHandle(map_->GenerateWaypoints(distance));
}

TopologyHandle *MapHandle::GetTopology() const {
  return new TopologyHandle(map_->GetTopology());
}

WaypointHandle::WaypointHandle(carla::SharedPtr<carla::client::Waypoint> waypoint)
    : waypoint_(std::move(waypoint)) {}

WaypointHandle::~WaypointHandle() = default;

uint64_t WaypointHandle::GetId() const {
  return waypoint_->GetId();
}

int32_t WaypointHandle::GetRoadId() const {
  return waypoint_->GetRoadId();
}

int32_t WaypointHandle::GetSectionId() const {
  return waypoint_->GetSectionId();
}

int32_t WaypointHandle::GetLaneId() const {
  return waypoint_->GetLaneId();
}

double WaypointHandle::GetDistance() const {
  return waypoint_->GetDistance();
}

TransformValue WaypointHandle::GetTransform() const {
  return FromCarlaTransform(waypoint_->GetTransform());
}

bool WaypointHandle::IsJunction() const {
  return waypoint_->IsJunction();
}

double WaypointHandle::GetLaneWidth() const {
  return waypoint_->GetLaneWidth();
}

WaypointListHandle *WaypointHandle::Next(double distance) const {
  return new WaypointListHandle(waypoint_->GetNext(distance));
}

WaypointListHandle *WaypointHandle::Previous(double distance) const {
  return new WaypointListHandle(waypoint_->GetPrevious(distance));
}

WaypointHandle *WaypointHandle::GetRight() const {
  auto waypoint = waypoint_->GetRight();
  if (!waypoint) {
    return nullptr;
  }
  return new WaypointHandle(waypoint);
}

WaypointHandle *WaypointHandle::GetLeft() const {
  auto waypoint = waypoint_->GetLeft();
  if (!waypoint) {
    return nullptr;
  }
  return new WaypointHandle(waypoint);
}

WaypointListHandle::WaypointListHandle(std::vector<carla::SharedPtr<carla::client::Waypoint>> waypoints)
    : waypoints_(std::move(waypoints)) {}

WaypointListHandle::~WaypointListHandle() = default;

size_t WaypointListHandle::Size() const {
  return waypoints_.size();
}

WaypointHandle *WaypointListHandle::Get(size_t index) const {
  if (index >= waypoints_.size()) {
    throw std::out_of_range("waypoint index out of range");
  }
  return new WaypointHandle(waypoints_[index]);
}

TopologyHandle::TopologyHandle(
    std::vector<std::pair<carla::SharedPtr<carla::client::Waypoint>,
                          carla::SharedPtr<carla::client::Waypoint>>> topology)
    : topology_(std::move(topology)) {}

TopologyHandle::~TopologyHandle() = default;

size_t TopologyHandle::Size() const {
  return topology_.size();
}

WaypointHandle *TopologyHandle::GetPrevious(size_t index) const {
  if (index >= topology_.size()) {
    return nullptr;
  }
  return new WaypointHandle(topology_[index].first);
}

WaypointHandle *TopologyHandle::GetNext(size_t index) const {
  if (index >= topology_.size()) {
    return nullptr;
  }
  return new WaypointHandle(topology_[index].second);
}

BlueprintHandle::BlueprintHandle(carla::client::ActorBlueprint blueprint)
    : blueprint_(std::make_unique<carla::client::ActorBlueprint>(std::move(blueprint))) {}

BlueprintHandle::~BlueprintHandle() = default;

std::string BlueprintHandle::GetId() const {
  return blueprint_->GetId();
}

void BlueprintHandle::SetAttribute(const std::string &key, const std::string &value) {
  blueprint_->SetAttribute(key, value);
}

const carla::client::ActorBlueprint &BlueprintHandle::Get() const {
  return *blueprint_;
}

BlueprintLibraryHandle::BlueprintLibraryHandle(carla::SharedPtr<carla::client::BlueprintLibrary> library)
    : library_(std::move(library)) {}

BlueprintLibraryHandle::~BlueprintLibraryHandle() = default;

BlueprintListHandle *BlueprintLibraryHandle::Filter(const std::string &pattern) const {
  std::vector<carla::client::ActorBlueprint> blueprints;
  auto filtered = library_->Filter(pattern);
  blueprints.reserve(filtered->size());
  for (const auto &blueprint : *filtered) {
    blueprints.push_back(blueprint);
  }
  return new BlueprintListHandle(std::move(blueprints));
}

BlueprintHandle *BlueprintLibraryHandle::Find(const std::string &id) const {
  const auto *blueprint = library_->Find(id);
  if (!blueprint) {
    return nullptr;
  }
  return new BlueprintHandle(*blueprint);
}

BlueprintListHandle::BlueprintListHandle(std::vector<carla::client::ActorBlueprint> blueprints)
    : blueprints_(std::move(blueprints)) {}

// The list owns copies of the blueprints, never the handles it hands out:
// Get() returns a fresh handle, so the caller can delete it without the
// list touching the same block.
BlueprintListHandle::~BlueprintListHandle() = default;

size_t BlueprintListHandle::Size() const {
  return blueprints_.size();
}

BlueprintHandle *BlueprintListHandle::Get(size_t index) const {
  if (index >= blueprints_.size()) {
    throw std::out_of_range("blueprint index out of range");
  }
  return new BlueprintHandle(blueprints_[index]);
}

ActorHandle::ActorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)) {}

ActorHandle::~ActorHandle() = default;

uint32_t ActorHandle::GetId() const {
  return actor_->GetId();
}

std::string ActorHandle::GetTypeId() const {
  return actor_->GetTypeId();
}

TransformValue ActorHandle::GetTransform() const {
  return FromCarlaTransform(actor_->GetTransform());
}

ActorHandle *ActorHandle::GetParent() const {
  auto parent = actor_->GetParent();
  if (!parent) {
    return nullptr;
  }
  return new ActorHandle(parent);
}

void ActorHandle::SetTransform(const TransformValue &transform) {
  actor_->SetTransform(ToCarlaTransform(transform));
}

void ActorHandle::SetLocation(const LocationValue &location) {
  actor_->SetLocation(carla::geom::Location(
      static_cast<float>(location.x),
      static_cast<float>(location.y),
      static_cast<float>(location.z)));
}

Vector3DValue ActorHandle::GetVelocity() const {
  return FromCarlaVector(actor_->GetVelocity());
}

Vector3DValue ActorHandle::GetAngularVelocity() const {
  return FromCarlaVector(actor_->GetAngularVelocity());
}

Vector3DValue ActorHandle::GetAcceleration() const {
  return FromCarlaVector(actor_->GetAcceleration());
}

void ActorHandle::SetSimulatePhysics(bool enabled) {
  actor_->SetSimulatePhysics(enabled);
}

bool ActorHandle::IsAlive() const {
  return actor_->IsAlive();
}

bool ActorHandle::IsDormant() const {
  return actor_->IsDormant();
}

bool ActorHandle::IsActive() const {
  return actor_->IsActive();
}

bool ActorHandle::Destroy() const {
  return actor_->Destroy();
}

void ActorHandle::SetAutopilot(bool enabled, uint16_t traffic_manager_port) {
  auto vehicle = boost::dynamic_pointer_cast<carla::client::Vehicle>(actor_);
  if (!vehicle) {
    throw std::runtime_error("actor is not a CARLA vehicle");
  }
  vehicle->SetAutopilot(enabled, traffic_manager_port);
}

void ActorHandle::ApplyVehicleControl(float throttle,
                                      float steer,
                                      float brake,
                                      bool hand_brake,
                                      bool reverse) {
  auto vehicle = boost::dynamic_pointer_cast<carla::client::Vehicle>(actor_);
  if (!vehicle) {
    throw std::runtime_error("actor is not a CARLA vehicle");
  }

  carla::rpc::VehicleControl control;
  control.throttle = throttle;
  control.steer = steer;
  control.brake = brake;
  control.hand_brake = hand_brake;
  control.reverse = reverse;
  vehicle->ApplyControl(control);
}

void ActorHandle::ApplyWalkerControl(float direction_x,
                                     float direction_y,
                                     float direction_z,
                                     float speed,
                                     bool jump) {
  auto walker = boost::dynamic_pointer_cast<carla::client::Walker>(actor_);
  if (!walker) {
    throw std::runtime_error("actor is not a CARLA walker");
  }

  carla::rpc::WalkerControl control;
  control.direction.x = direction_x;
  control.direction.y = direction_y;
  control.direction.z = direction_z;
  control.speed = speed;
  control.jump = jump;
  walker->ApplyControl(control);
}

float ActorHandle::GetWalkerControlDirectionX() const {
  auto walker = boost::dynamic_pointer_cast<carla::client::Walker>(actor_);
  if (!walker) {
    throw std::runtime_error("actor is not a CARLA walker");
  }
  return walker->GetWalkerControl().direction.x;
}

float ActorHandle::GetWalkerControlDirectionY() const {
  auto walker = boost::dynamic_pointer_cast<carla::client::Walker>(actor_);
  if (!walker) {
    throw std::runtime_error("actor is not a CARLA walker");
  }
  return walker->GetWalkerControl().direction.y;
}

float ActorHandle::GetWalkerControlDirectionZ() const {
  auto walker = boost::dynamic_pointer_cast<carla::client::Walker>(actor_);
  if (!walker) {
    throw std::runtime_error("actor is not a CARLA walker");
  }
  return walker->GetWalkerControl().direction.z;
}

float ActorHandle::GetWalkerControlSpeed() const {
  auto walker = boost::dynamic_pointer_cast<carla::client::Walker>(actor_);
  if (!walker) {
    throw std::runtime_error("actor is not a CARLA walker");
  }
  return walker->GetWalkerControl().speed;
}

bool ActorHandle::GetWalkerControlJump() const {
  auto walker = boost::dynamic_pointer_cast<carla::client::Walker>(actor_);
  if (!walker) {
    throw std::runtime_error("actor is not a CARLA walker");
  }
  return walker->GetWalkerControl().jump;
}

void ActorHandle::StartWalkerController() {
  auto controller = boost::dynamic_pointer_cast<carla::client::WalkerAIController>(actor_);
  if (!controller) {
    throw std::runtime_error("actor is not a CARLA walker controller");
  }
  controller->Start();
}

void ActorHandle::StopWalkerController() {
  auto controller = boost::dynamic_pointer_cast<carla::client::WalkerAIController>(actor_);
  if (!controller) {
    throw std::runtime_error("actor is not a CARLA walker controller");
  }
  controller->Stop();
}

void ActorHandle::GoToLocationWalkerController(const LocationValue &destination) {
  auto controller = boost::dynamic_pointer_cast<carla::client::WalkerAIController>(actor_);
  if (!controller) {
    throw std::runtime_error("actor is not a CARLA walker controller");
  }
  controller->GoToLocation(ToCarlaLocation(destination));
}

void ActorHandle::SetWalkerControllerMaxSpeed(float max_speed) {
  auto controller = boost::dynamic_pointer_cast<carla::client::WalkerAIController>(actor_);
  if (!controller) {
    throw std::runtime_error("actor is not a CARLA walker controller");
  }
  controller->SetMaxSpeed(max_speed);
}

const carla::SharedPtr<carla::client::Actor> &ActorHandle::Get() const {
  return actor_;
}

TransformListHandle::TransformListHandle(std::vector<TransformValue> transforms)
    : transforms_(std::move(transforms)) {}

TransformListHandle::~TransformListHandle() = default;

size_t TransformListHandle::Size() const {
  return transforms_.size();
}

TransformValue TransformListHandle::Get(size_t index) const {
  if (index >= transforms_.size()) {
    throw std::out_of_range("transform index out of range");
  }
  return transforms_[index];
}

StringListHandle::StringListHandle(std::vector<std::string> values)
    : values_(std::move(values)) {}

StringListHandle::~StringListHandle() = default;

size_t StringListHandle::Size() const {
  return values_.size();
}

std::string StringListHandle::Get(size_t index) const {
  if (index >= values_.size()) {
    throw std::out_of_range("string index out of range");
  }
  return values_[index];
}

CameraImageHandle::CameraImageHandle(size_t frame,
                                     double timestamp,
                                     uint32_t width,
                                     uint32_t height,
                                     std::vector<uint8_t> bgra)
    : frame_(frame),
      timestamp_(timestamp),
      width_(width),
      height_(height),
      bgra_(std::move(bgra)) {}

CameraImageHandle::~CameraImageHandle() = default;

size_t CameraImageHandle::GetFrame() const {
  return frame_;
}

double CameraImageHandle::GetTimestamp() const {
  return timestamp_;
}

uint32_t CameraImageHandle::GetWidth() const {
  return width_;
}

uint32_t CameraImageHandle::GetHeight() const {
  return height_;
}

size_t CameraImageHandle::Size() const {
  return bgra_.size();
}

const uint8_t *CameraImageHandle::Data() const {
  return bgra_.data();
}

CameraSensorHandle::CameraSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto image = boost::dynamic_pointer_cast<carla::sensor::data::Image>(data);
    if (!image) {
      return;
    }

    FrameData frame;
    frame.frame = image->GetFrame();
    frame.timestamp = image->GetTimestamp();
    frame.width = image->GetWidth();
    frame.height = image->GetHeight();
    frame.bgra.resize(image->size() * sizeof(carla::sensor::data::Color));
    std::memcpy(frame.bgra.data(), image->data(), frame.bgra.size());

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_frame_ = std::move(frame);
      has_frame_ = true;
    }
    condition_.notify_one();
  });
}

CameraSensorHandle::~CameraSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

CameraImageHandle *CameraSensorHandle::PollImage(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_frame_; });
  if (!ready) {
    return nullptr;
  }

  has_frame_ = false;
  FrameData frame = latest_frame_;
  return new CameraImageHandle(
      frame.frame,
      frame.timestamp,
      frame.width,
      frame.height,
      std::move(frame.bgra));
}

uint32_t CameraSensorHandle::GetId() const {
  return actor_->GetId();
}

bool CameraSensorHandle::Destroy() const {
  return actor_->Destroy();
}

std::string CameraSensorHandle::GetBlueprintId() const {
  return actor_->GetTypeId();
}

CollisionEventHandle::CollisionEventHandle(size_t frame,
                                           double timestamp,
                                           uint32_t actor_id,
                                           uint32_t other_actor_id,
                                           std::string other_actor_type_id,
                                           double normal_impulse_x,
                                           double normal_impulse_y,
                                           double normal_impulse_z)
    : frame_(frame),
      timestamp_(timestamp),
      actor_id_(actor_id),
      other_actor_id_(other_actor_id),
      other_actor_type_id_(std::move(other_actor_type_id)),
      normal_impulse_x_(normal_impulse_x),
      normal_impulse_y_(normal_impulse_y),
      normal_impulse_z_(normal_impulse_z) {}

CollisionEventHandle::~CollisionEventHandle() = default;

size_t CollisionEventHandle::GetFrame() const {
  return frame_;
}

double CollisionEventHandle::GetTimestamp() const {
  return timestamp_;
}

uint32_t CollisionEventHandle::GetActorId() const {
  return actor_id_;
}

uint32_t CollisionEventHandle::GetOtherActorId() const {
  return other_actor_id_;
}

std::string CollisionEventHandle::GetOtherActorTypeId() const {
  return other_actor_type_id_;
}

double CollisionEventHandle::GetNormalImpulseX() const {
  return normal_impulse_x_;
}

double CollisionEventHandle::GetNormalImpulseY() const {
  return normal_impulse_y_;
}

double CollisionEventHandle::GetNormalImpulseZ() const {
  return normal_impulse_z_;
}

CollisionSensorHandle::CollisionSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto collision = boost::dynamic_pointer_cast<carla::sensor::data::CollisionEvent>(data);
    if (!collision) {
      return;
    }

    auto actor = collision->GetActor();
    auto other_actor = collision->GetOtherActor();
    auto impulse = collision->GetNormalImpulse();

    EventData event;
    event.frame = collision->GetFrame();
    event.timestamp = collision->GetTimestamp();
    event.actor_id = actor ? actor->GetId() : 0u;
    event.other_actor_id = other_actor ? other_actor->GetId() : 0u;
    event.other_actor_type_id = other_actor ? other_actor->GetTypeId() : "";
    event.normal_impulse_x = impulse.x;
    event.normal_impulse_y = impulse.y;
    event.normal_impulse_z = impulse.z;

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_event_ = std::move(event);
      has_event_ = true;
    }
    condition_.notify_one();
  });
}

CollisionSensorHandle::~CollisionSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

CollisionEventHandle *CollisionSensorHandle::PollEvent(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_event_; });
  if (!ready) {
    return nullptr;
  }

  has_event_ = false;
  EventData event = latest_event_;
  return new CollisionEventHandle(
      event.frame,
      event.timestamp,
      event.actor_id,
      event.other_actor_id,
      event.other_actor_type_id,
      event.normal_impulse_x,
      event.normal_impulse_y,
      event.normal_impulse_z);
}

uint32_t CollisionSensorHandle::GetId() const {
  return actor_->GetId();
}

bool CollisionSensorHandle::Destroy() const {
  return actor_->Destroy();
}

LidarMeasurementHandle::LidarMeasurementHandle(size_t frame,
                                               double timestamp,
                                               float horizontal_angle,
                                               uint32_t channel_count,
                                               std::vector<float> points)
    : frame_(frame),
      timestamp_(timestamp),
      horizontal_angle_(horizontal_angle),
      channel_count_(channel_count),
      points_(std::move(points)) {}

LidarMeasurementHandle::~LidarMeasurementHandle() = default;

size_t LidarMeasurementHandle::GetFrame() const {
  return frame_;
}

double LidarMeasurementHandle::GetTimestamp() const {
  return timestamp_;
}

float LidarMeasurementHandle::GetHorizontalAngle() const {
  return horizontal_angle_;
}

uint32_t LidarMeasurementHandle::GetChannelCount() const {
  return channel_count_;
}

size_t LidarMeasurementHandle::PointCount() const {
  return points_.size() / 4u;
}

size_t LidarMeasurementHandle::Size() const {
  return points_.size();
}

const float *LidarMeasurementHandle::Data() const {
  return points_.data();
}

LidarSensorHandle::LidarSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto lidar = boost::dynamic_pointer_cast<carla::sensor::data::LidarMeasurement>(data);
    if (!lidar) {
      return;
    }

    MeasurementData measurement;
    measurement.frame = lidar->GetFrame();
    measurement.timestamp = lidar->GetTimestamp();
    measurement.horizontal_angle = lidar->GetHorizontalAngle();
    measurement.channel_count = lidar->GetChannelCount();
    measurement.points.reserve(lidar->size() * 4u);
    for (const auto &detection : *lidar) {
      measurement.points.push_back(detection.point.x);
      measurement.points.push_back(detection.point.y);
      measurement.points.push_back(detection.point.z);
      measurement.points.push_back(detection.intensity);
    }

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_measurement_ = std::move(measurement);
      has_measurement_ = true;
    }
    condition_.notify_one();
  });
}

LidarSensorHandle::~LidarSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

LidarMeasurementHandle *LidarSensorHandle::PollMeasurement(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_measurement_; });
  if (!ready) {
    return nullptr;
  }

  has_measurement_ = false;
  MeasurementData measurement = latest_measurement_;
  return new LidarMeasurementHandle(
      measurement.frame,
      measurement.timestamp,
      measurement.horizontal_angle,
      measurement.channel_count,
      std::move(measurement.points));
}

uint32_t LidarSensorHandle::GetId() const {
  return actor_->GetId();
}

bool LidarSensorHandle::Destroy() const {
  return actor_->Destroy();
}

OpticalFlowImageHandle::OpticalFlowImageHandle(size_t frame,
                                               double timestamp,
                                               uint32_t width,
                                               uint32_t height,
                                               std::vector<float> flow)
    : frame_(frame),
      timestamp_(timestamp),
      width_(width),
      height_(height),
      flow_(std::move(flow)) {}

OpticalFlowImageHandle::~OpticalFlowImageHandle() = default;

size_t OpticalFlowImageHandle::GetFrame() const {
  return frame_;
}

double OpticalFlowImageHandle::GetTimestamp() const {
  return timestamp_;
}

uint32_t OpticalFlowImageHandle::GetWidth() const {
  return width_;
}

uint32_t OpticalFlowImageHandle::GetHeight() const {
  return height_;
}

size_t OpticalFlowImageHandle::PixelCount() const {
  return static_cast<size_t>(width_) * static_cast<size_t>(height_);
}

size_t OpticalFlowImageHandle::Size() const {
  return flow_.size();
}

const float *OpticalFlowImageHandle::Data() const {
  return flow_.data();
}

OpticalFlowSensorHandle::OpticalFlowSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto flow = boost::dynamic_pointer_cast<carla::sensor::data::OpticalFlowImage>(data);
    if (!flow) {
      return;
    }

    FrameData frame;
    frame.frame = flow->GetFrame();
    frame.timestamp = flow->GetTimestamp();
    frame.width = flow->GetWidth();
    frame.height = flow->GetHeight();
    // The optical flow pixel holds the two components of the vector:
    // they go to the buffer as (x, y), one pixel after the other.
    frame.flow.resize(flow->size() * 2u);
    const auto *pixels = flow->data();
    for (size_t i = 0u; i < flow->size(); ++i) {
      frame.flow[2u * i] = pixels[i].x;
      frame.flow[2u * i + 1u] = pixels[i].y;
    }

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_frame_ = std::move(frame);
      has_frame_ = true;
    }
    condition_.notify_one();
  });
}

OpticalFlowSensorHandle::~OpticalFlowSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

OpticalFlowImageHandle *OpticalFlowSensorHandle::PollImage(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_frame_; });
  if (!ready) {
    return nullptr;
  }

  has_frame_ = false;
  FrameData frame = latest_frame_;
  return new OpticalFlowImageHandle(
      frame.frame,
      frame.timestamp,
      frame.width,
      frame.height,
      std::move(frame.flow));
}

uint32_t OpticalFlowSensorHandle::GetId() const {
  return actor_->GetId();
}

bool OpticalFlowSensorHandle::Destroy() const {
  return actor_->Destroy();
}

DvsEventArrayHandle::DvsEventArrayHandle(size_t frame,
                                         double timestamp,
                                         uint32_t width,
                                         uint32_t height,
                                         std::vector<double> events)
    : frame_(frame),
      timestamp_(timestamp),
      width_(width),
      height_(height),
      events_(std::move(events)) {}

DvsEventArrayHandle::~DvsEventArrayHandle() = default;

size_t DvsEventArrayHandle::GetFrame() const {
  return frame_;
}

double DvsEventArrayHandle::GetTimestamp() const {
  return timestamp_;
}

uint32_t DvsEventArrayHandle::GetWidth() const {
  return width_;
}

uint32_t DvsEventArrayHandle::GetHeight() const {
  return height_;
}

size_t DvsEventArrayHandle::EventCount() const {
  return events_.size() / 4u;
}

size_t DvsEventArrayHandle::Size() const {
  return events_.size();
}

const double *DvsEventArrayHandle::Data() const {
  return events_.data();
}

DvsSensorHandle::DvsSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto batch = boost::dynamic_pointer_cast<carla::sensor::data::DVSEventArray>(data);
    if (!batch) {
      return;
    }

    EventData events;
    events.frame = batch->GetFrame();
    events.timestamp = batch->GetTimestamp();
    events.width = batch->GetWidth();
    events.height = batch->GetHeight();
    // The event of the server is 13 bytes long and packed, with a
    // 64 bit timestamp. It crosses the boundary as four doubles:
    // x, y, the timestamp in nanoseconds and the polarity.
    events.events.reserve(batch->size() * 4u);
    for (const auto &event : *batch) {
      events.events.push_back(static_cast<double>(event.x));
      events.events.push_back(static_cast<double>(event.y));
      events.events.push_back(static_cast<double>(event.t));
      events.events.push_back(event.pol ? 1.0 : -1.0);
    }

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_events_ = std::move(events);
      has_events_ = true;
    }
    condition_.notify_one();
  });
}

DvsSensorHandle::~DvsSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

DvsEventArrayHandle *DvsSensorHandle::PollEvents(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_events_; });
  if (!ready) {
    return nullptr;
  }

  has_events_ = false;
  EventData events = latest_events_;
  return new DvsEventArrayHandle(
      events.frame,
      events.timestamp,
      events.width,
      events.height,
      std::move(events.events));
}

uint32_t DvsSensorHandle::GetId() const {
  return actor_->GetId();
}

bool DvsSensorHandle::Destroy() const {
  return actor_->Destroy();
}

RadarMeasurementHandle::RadarMeasurementHandle(size_t frame,
                                               double timestamp,
                                               std::vector<float> detections)
    : frame_(frame),
      timestamp_(timestamp),
      detections_(std::move(detections)) {}

RadarMeasurementHandle::~RadarMeasurementHandle() = default;

size_t RadarMeasurementHandle::GetFrame() const {
  return frame_;
}

double RadarMeasurementHandle::GetTimestamp() const {
  return timestamp_;
}

size_t RadarMeasurementHandle::DetectionCount() const {
  return detections_.size() / 4u;
}

size_t RadarMeasurementHandle::Size() const {
  return detections_.size();
}

const float *RadarMeasurementHandle::Data() const {
  return detections_.data();
}

RadarSensorHandle::RadarSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto measurement = boost::dynamic_pointer_cast<carla::sensor::data::RadarMeasurement>(data);
    if (!measurement) {
      return;
    }

    MeasurementData result;
    result.frame = measurement->GetFrame();
    result.timestamp = measurement->GetTimestamp();
    // The detection of the server is four floats: the radial
    // velocity, the azimuth, the altitude and the depth.
    result.detections.reserve(measurement->size() * 4u);
    for (const auto &detection : *measurement) {
      result.detections.push_back(detection.velocity);
      result.detections.push_back(detection.azimuth);
      result.detections.push_back(detection.altitude);
      result.detections.push_back(detection.depth);
    }

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_measurement_ = std::move(result);
      has_measurement_ = true;
    }
    condition_.notify_one();
  });
}

RadarSensorHandle::~RadarSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

RadarMeasurementHandle *RadarSensorHandle::PollMeasurement(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_measurement_; });
  if (!ready) {
    return nullptr;
  }

  has_measurement_ = false;
  MeasurementData measurement = latest_measurement_;
  return new RadarMeasurementHandle(
      measurement.frame,
      measurement.timestamp,
      std::move(measurement.detections));
}

uint32_t RadarSensorHandle::GetId() const {
  return actor_->GetId();
}

bool RadarSensorHandle::Destroy() const {
  return actor_->Destroy();
}

GnssMeasurementHandle::GnssMeasurementHandle(size_t frame,
                                             double timestamp,
                                             double latitude,
                                             double longitude,
                                             double altitude)
    : frame_(frame),
      timestamp_(timestamp),
      latitude_(latitude),
      longitude_(longitude),
      altitude_(altitude) {}

GnssMeasurementHandle::~GnssMeasurementHandle() = default;

size_t GnssMeasurementHandle::GetFrame() const {
  return frame_;
}

double GnssMeasurementHandle::GetTimestamp() const {
  return timestamp_;
}

double GnssMeasurementHandle::GetLatitude() const {
  return latitude_;
}

double GnssMeasurementHandle::GetLongitude() const {
  return longitude_;
}

double GnssMeasurementHandle::GetAltitude() const {
  return altitude_;
}

GnssSensorHandle::GnssSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto gnss = boost::dynamic_pointer_cast<carla::sensor::data::GnssMeasurement>(data);
    if (!gnss) {
      return;
    }

    MeasurementData measurement;
    measurement.frame = gnss->GetFrame();
    measurement.timestamp = gnss->GetTimestamp();
    measurement.latitude = gnss->GetLatitude();
    measurement.longitude = gnss->GetLongitude();
    measurement.altitude = gnss->GetAltitude();

    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_measurement_ = measurement;
      has_measurement_ = true;
    }
    condition_.notify_one();
  });
}

GnssSensorHandle::~GnssSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

GnssMeasurementHandle *GnssSensorHandle::PollMeasurement(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_measurement_; });
  if (!ready) {
    return nullptr;
  }

  has_measurement_ = false;
  MeasurementData measurement = latest_measurement_;
  return new GnssMeasurementHandle(
      measurement.frame,
      measurement.timestamp,
      measurement.latitude,
      measurement.longitude,
      measurement.altitude);
}

uint32_t GnssSensorHandle::GetId() const {
  return actor_->GetId();
}

bool GnssSensorHandle::Destroy() const {
  return actor_->Destroy();
}

LaneInvasionEventHandle::LaneInvasionEventHandle(size_t frame,
                                                 double timestamp,
                                                 uint32_t actor_id,
                                                 std::vector<double> markings)
    : frame_(frame),
      timestamp_(timestamp),
      actor_id_(actor_id),
      markings_(std::move(markings)) {}

LaneInvasionEventHandle::~LaneInvasionEventHandle() = default;

size_t LaneInvasionEventHandle::GetFrame() const {
  return frame_;
}

double LaneInvasionEventHandle::GetTimestamp() const {
  return timestamp_;
}

uint32_t LaneInvasionEventHandle::GetActorId() const {
  return actor_id_;
}

size_t LaneInvasionEventHandle::MarkingCount() const {
  return markings_.size() / 4u;
}

size_t LaneInvasionEventHandle::Size() const {
  return markings_.size();
}

const double *LaneInvasionEventHandle::Data() const {
  return markings_.data();
}

uint64_t LaneInvasionSensorHandle::GetCallbackCount() const {
  return callback_count_.load();
}

uint64_t LaneInvasionSensorHandle::GetCrossedMarkingCount() const {
  return crossed_markings_.load();
}

LaneInvasionSensorHandle::LaneInvasionSensorHandle(carla::SharedPtr<carla::client::Actor> actor)
    : actor_(std::move(actor)),
      sensor_(boost::dynamic_pointer_cast<carla::client::Sensor>(actor_)) {
  if (!sensor_) {
    throw std::runtime_error("spawned actor is not a CARLA sensor");
  }

  sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
    auto event = boost::dynamic_pointer_cast<carla::sensor::data::LaneInvasionEvent>(data);
    if (!event) {
      return;
    }
    // The counter says whether the callback of the client fires at
    // all: the lane invasion sensor is computed by the client, and a
    // sensor that never calls back is a sensor that does not work.
    callback_count_.fetch_add(1u);

    EventData result;
    result.frame = event->GetFrame();
    result.timestamp = event->GetTimestamp();
    // The parent of the event may already be dead when the event
    // arrives: the client throws in that case, and the id of the
    // actor is simply unknown.
    result.actor_id = 0u;
    try {
      auto parent = event->GetActor();
      if (parent) {
        result.actor_id = parent->GetId();
      }
    } catch (const std::exception &) {
      result.actor_id = 0u;
    }
    // The marking goes to the buffer as four doubles: the type, the
    // color, the bit field of the lane change and the width.
    result.markings.reserve(event->GetCrossedLaneMarkings().size() * 4u);
    for (const auto &marking : event->GetCrossedLaneMarkings()) {
      result.markings.push_back(static_cast<double>(static_cast<int>(marking.type)));
      result.markings.push_back(static_cast<double>(static_cast<int>(marking.color)));
      result.markings.push_back(static_cast<double>(static_cast<int>(marking.lane_change)));
      result.markings.push_back(marking.width);
    }

    crossed_markings_.fetch_add(result.markings.size() / 4u);
    {
      std::lock_guard<std::mutex> lock(mutex_);
      latest_event_ = std::move(result);
      has_event_ = true;
    }
    condition_.notify_one();
  });
}

LaneInvasionSensorHandle::~LaneInvasionSensorHandle() {
  if (sensor_ && sensor_->IsListening()) {
    sensor_->Stop();
  }
}

LaneInvasionEventHandle *LaneInvasionSensorHandle::PollEvent(long long timeout_millis) {
  std::unique_lock<std::mutex> lock(mutex_);
  const bool ready = condition_.wait_for(
      lock,
      std::chrono::milliseconds(timeout_millis),
      [this] { return has_event_; });
  if (!ready) {
    return nullptr;
  }

  has_event_ = false;
  EventData event = latest_event_;
  return new LaneInvasionEventHandle(
      event.frame,
      event.timestamp,
      event.actor_id,
      std::move(event.markings));
}

uint32_t LaneInvasionSensorHandle::GetId() const {
  return actor_->GetId();
}

bool LaneInvasionSensorHandle::Destroy() const {
  return actor_->Destroy();
}

ActorListHandle::ActorListHandle(std::vector<carla::SharedPtr<carla::client::Actor>> actors)
    : actors_(std::move(actors)) {}

ActorListHandle::~ActorListHandle() = default;

size_t ActorListHandle::Size() const {
  return actors_.size();
}

ActorHandle *ActorListHandle::Get(size_t index) const {
  if (index >= actors_.size()) {
    throw std::out_of_range("actor index out of range");
  }
  return new ActorHandle(actors_[index]);
}

void DeleteClientHandle(ClientHandle *handle) {
  delete handle;
}

void DeleteWorldHandle(WorldHandle *handle) {
  delete handle;
}

void DeleteDebugHelperHandle(DebugHelperHandle *handle) {
  delete handle;
}

void DeleteMapHandle(MapHandle *handle) {
  delete handle;
}

void DeleteWaypointHandle(WaypointHandle *handle) {
  delete handle;
}

void DeleteWaypointListHandle(WaypointListHandle *handle) {
  delete handle;
}

void DeleteTopologyHandle(TopologyHandle *handle) {
  delete handle;
}

void DeleteBlueprintLibraryHandle(BlueprintLibraryHandle *handle) {
  delete handle;
}

void DeleteBlueprintListHandle(BlueprintListHandle *handle) {
  delete handle;
}

void DeleteBlueprintHandle(BlueprintHandle *handle) {
  delete handle;
}

void DeleteActorHandle(ActorHandle *handle) {
  delete handle;
}

void DeleteActorListHandle(ActorListHandle *handle) {
  delete handle;
}

void DeleteTransformListHandle(TransformListHandle *handle) {
  delete handle;
}

void DeleteStringListHandle(StringListHandle *handle) {
  delete handle;
}

void DeleteCameraSensorHandle(CameraSensorHandle *handle) {
  delete handle;
}

void DeleteCameraImageHandle(CameraImageHandle *handle) {
  delete handle;
}

void DeleteCollisionSensorHandle(CollisionSensorHandle *handle) {
  delete handle;
}

void DeleteCollisionEventHandle(CollisionEventHandle *handle) {
  delete handle;
}

void DeleteLidarSensorHandle(LidarSensorHandle *handle) {
  delete handle;
}

void DeleteLidarMeasurementHandle(LidarMeasurementHandle *handle) {
  delete handle;
}

void DeleteOpticalFlowSensorHandle(OpticalFlowSensorHandle *handle) {
  delete handle;
}

void DeleteOpticalFlowImageHandle(OpticalFlowImageHandle *handle) {
  delete handle;
}

void DeleteDvsSensorHandle(DvsSensorHandle *handle) {
  delete handle;
}

void DeleteDvsEventArrayHandle(DvsEventArrayHandle *handle) {
  delete handle;
}

void DeleteRadarSensorHandle(RadarSensorHandle *handle) {
  delete handle;
}

void DeleteRadarMeasurementHandle(RadarMeasurementHandle *handle) {
  delete handle;
}

void DeleteGnssSensorHandle(GnssSensorHandle *handle) {
  delete handle;
}

void DeleteGnssMeasurementHandle(GnssMeasurementHandle *handle) {
  delete handle;
}

void DeleteLaneInvasionSensorHandle(LaneInvasionSensorHandle *handle) {
  delete handle;
}

void DeleteLaneInvasionEventHandle(LaneInvasionEventHandle *handle) {
  delete handle;
}

} // namespace carlajava
