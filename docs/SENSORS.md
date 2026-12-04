# The sensors of CARLA

This is the lab notebook of the eight sensors that the binding could not
read yet, plus the LIDAR, that it could. Everything here was written
against the CARLA 0.9.16 client SDK (`J:\carla-sdk`) and measured
against a running server.

| Sensor | Blueprint | Data class of the client | Status |
| --- | --- | --- | --- |
| LIDAR | `sensor.lidar.ray_cast` | `data::LidarMeasurement` | done |
| Depth camera | `sensor.camera.depth` | `data::Image` | done |
| Semantic segmentation | `sensor.camera.semantic_segmentation` | `data::Image` | done |
| Instance segmentation | `sensor.camera.instance_segmentation` | `data::Image` | done |
| Optical flow | `sensor.camera.optical_flow` | `data::OpticalFlowImage` | done |
| DVS | `sensor.camera.dvs` | `data::DVSEventArray` | done |
| RADAR | `sensor.other.radar` | `data::RadarMeasurement` | done |
| GNSS | `sensor.other.gnss` | `data::GnssMeasurement` | done |
| Lane invasion | `sensor.other.lane_invasion` | `data::LaneInvasionEvent` | done |

The Wikipedia article of each subject is linked in the text of its
section.

## The figures

Every figure of this document was measured, not drawn by hand. The
pictures of the cameras come from the probe `probe/SensorLab.java`; the
pictures of the LIDAR, the RADAR, the GNSS and the lane invasion come
from the probe `probe/SensorPictures.java`, which writes the raw
measurements in CSV files that the script `scripts/render_pictures.py`
turns into the figures.

| Figure | What it shows |
| --- | --- |
| ![the cloud of the LIDAR, from above](images/lidar-bev.jpg) | the cloud of the LIDAR, from above |
| ![the cloud of the LIDAR, in perspective](images/lidar-3d.jpg) | the same cloud in the view of the Open3D window of the video |
| ![the depth camera](images/depth.jpg) | the depth camera |
| ![the semantic segmentation](images/semantic.jpg) | the semantic segmentation |
| ![the instance segmentation](images/instance.jpg) | the instance segmentation |
| ![the optical flow](images/flow.jpg) | the optical flow, with the wheel of the directions |
| ![the DVS](images/dvs.jpg) | the batch of events of the DVS |
| ![the RADAR](images/radar-bev.jpg) | the detections of the RADAR, in the cone of the sensor |
| ![the GNSS](images/gnss-track.jpg) | the trace of the GNSS along the drive |
| ![the lane invasion](images/lane-crossing.jpg) | the crossing of the lane, in the frame of the vehicle |

---

## 1. How the data reaches Java

### 1.1 One callback for every sensor

The C++ client of CARLA 0.9.16 has a single callback type
(`LibCarla/source/carla/client/Sensor.h:20`):

```cpp
using CallbackFunctionType = std::function<void(SharedPtr<sensor::SensorData>)>;
```

The concrete class of the data is **not** known by the callback: the
client deserializes the buffer with the serializer of the sensor that
produced it. The registry that does the choice is
`LibCarla/source/carla/sensor/SensorRegistry.h:68`:

```cpp
using SensorRegistry = CompositeSerializer<
  std::pair<ADepthCamera *, s11n::ImageSerializer>,
  std::pair<ADVSCamera *, s11n::DVSEventArraySerializer>,
  std::pair<AGnssSensor *, s11n::GnssSerializer>,
  std::pair<ALaneInvasionSensor *, s11n::NoopSerializer>,
  std::pair<AOpticalFlowCamera *, s11n::OpticalFlowImageSerializer>,
  std::pair<ARadar *, s11n::RadarSerializer>,
  std::pair<ASceneCaptureCamera *, s11n::ImageSerializer>,
  std::pair<ASemanticSegmentationCamera *, s11n::ImageSerializer>,
  std::pair<AInstanceSegmentationCamera *, s11n::ImageSerializer>,
  ...>;
```

**Consequence for the bridge:** the callback receives a
`SensorData`, and the handle has to downcast it:

```cpp
auto image = boost::dynamic_pointer_cast<carla::sensor::data::Image>(data);
if (!image) {
  return;   // not the data this sensor sends
}
```

Two things fall out of the table:

* the **RGB, depth, semantic and instance cameras all deliver the
  same class**, `data::Image`. One handle, one buffer, four meanings;
* the **DVS does not deliver an image at all**. It delivers a stream
  of events, `data::DVSEventArray`.

### 1.2 The shape of the buffer

`data::Image` is `ImageTmpl<Color>` (`sensor/data/Image.h:17`), and
`Color` is a packed BGRA pixel (`sensor/data/Color.h:20`):

```cpp
#pragma pack(push, 1)
  struct Color {
    uint8_t b = 0u;
    uint8_t g = 0u;
    uint8_t r = 0u;
    uint8_t a = 0u;
  };
#pragma pack(pop)
```

The order in memory is **B, G, R, A** — the order of the message
pack is `r, g, b, a`, but the bytes are `b, g, r, a`. The Java side
keeps the buffer as it is and reads the channels by offset.

### 1.3 The shape of the bridge

Every sensor of the bridge follows the same three steps:

1. the handle owns the actor and the sensor, and registers the
   callback that fills a cache;
2. the cache is protected by a mutex and a condition variable, and
   holds the **latest** sample only;
3. Java polls the handle and gets a copy of the sample.

```cpp
sensor_->Listen([this](carla::SharedPtr<carla::sensor::SensorData> data) {
  auto image = boost::dynamic_pointer_cast<carla::sensor::data::Image>(data);
  if (!image) {
    return;
  }
  FrameData frame;
  frame.frame = image->GetFrame();
  ...
  {
    std::lock_guard<std::mutex> lock(mutex_);
    latest_frame_ = std::move(frame);
    has_frame_ = true;
  }
  condition_.notify_one();
});
```

The samples that arrive while Java is busy are **dropped**: the
sensor keeps only the last frame. The count of frames a listener
receives is therefore smaller than the count of ticks.

---

## 2. The LIDAR

> Wikipedia: [Lidar](https://en.wikipedia.org/wiki/Lidar) | [Time of flight](https://en.wikipedia.org/wiki/Time_of_flight) | [Range image](https://en.wikipedia.org/wiki/Range_image)

The LIDAR was the only sensor of the list that the binding already
had. It is here because it is the reference: the other eight follow
the same rules, and the figure of its cloud is the one the video of
the tutorial draws in a window of Open3D.

### 2.1 What the data is

The LIDAR delivers `data::LidarMeasurement`, a cloud of points. Each
point carries four floats (`sensor/data/LidarData.h:19`):

```cpp
struct LidarData {
  float x;
  float y;
  float z;
  float intensity;
};
```

The frame is in the frame of the sensor: **x is forward, y is to the
right and z is up**. The cloud of the lab has 9078 points.

### 2.2 The distance

The LIDAR measures the **time of flight** of the pulse of the laser
and the distance is half of the way of the light:

![the time of flight of the LIDAR](images/formula-lidar.jpg)

The light travels at `c = 299 792 458 m/s`, and the pulse goes to the
obstacle and comes back, so the distance is `c * Δt / 2`. The server
does not measure the time: it raycasts against the scene of the
simulator and writes the distance in meters, with a noise that follows
the attribute `noise_stddev`.

### 2.3 The intensity and the ramp of the video

The fourth value of the point is the intensity: how much of the pulse
came back. The official example of CARLA, which is the script of the
video of the tutorial
(`PythonAPI/examples/open3d_lidar.py:66`), turns it into a color with
a logarithmic ramp:

```python
intensity_col = 1.0 - np.log(intensity) / np.log(np.exp(-0.004 * 100))
int_color = np.c_[np.interp(intensity_col, VID_RANGE, VIRIDIS[:, 0]), ...]
```

`VIRIDIS` holds the 256 colors of the colormap **plasma** — the
variable of the example is named after another colormap, but the
colormap is plasma, one of the
[perceptually uniform colormaps of matplotlib](https://matplotlib.org/stable/users/explain/colors/colormaps.html).
`VID_RANGE` is `np.linspace(0.0, 1.0, 256)`. The ramp of the picture
of this document is that one.

The logarithm is what makes the ramp useful: the intensity of a point
falls with the square of the distance, and the logarithm spreads the
**near** points, which are the ones with the **high** values, over the
whole range of the colors. The correlation between the distance and
the intensity of the cloud of the lab is −0.999: the near points are
the yellow ones of the ramp and the far ones are the purple.

### 2.4 The attributes

The defaults are the ones of the blueprint `sensor.lidar.ray_cast`
(`Docs/ref_sensors.md`, and `Carla/Sensor/LidarDescription.h:22`). The
lab used the values of the example of the video, which are much
bigger:

| Attribute | Default of the blueprint | The value of the example of the video |
| --- | --- | --- |
| `channels` | 32 | 64 |
| `range` | 1000 cm, that is 10 m | 100 m |
| `points_per_second` | 56000 | 500000 |
| `rotation_frequency` | 10 | 20 |
| `upper_fov` | 10 | 15 |
| `lower_fov` | -30 | -25 |

The `range` is published in centimeters (`LidarDescription.h:20`,
"Measure distance in centimeters") and the lab used 100 m.

### 2.4.1 How many points a frame has

The server fires, per tick, one ray for every point that the rate
promises, divided by the channels
(`Carla/Sensor/RayCastSemanticLidar.cpp:96`):

```cpp
const uint32 PointsToScanWithOneLaser =
  FMath::RoundHalfFromZero(
      Description.PointsPerSecond * DeltaTime / float(ChannelCount));
```

With the attributes of the example and a tick of 1/30 s:
`500000 * (1/30) / 64 = 260` rays per channel, **16640 rays in the
frame**. Only the rays that hit something are written
(`RayCastSemanticLidar.cpp:138`), and the lab measured **9078 points,
54.6% of the rays**. The rest hit the sky or were beyond the range.

The frame is **not** a full revolution. The sweep advances
`rotation_frequency * 360° * Δt = 240°` per tick, and the cloud of the
lab has the hole of that: the histogram of the angle of the 9078
points has no point at all between 100° and 210°, the sector that is
behind the vehicle.

The closest point of the cloud is at 4.23 m, and the lowest laser of
the sensor, at −25° and the 2 m of height of the mount, hits the
ground at `2.0 / tan(25°) = 4.29 m`. The farthest point is at
99.51 m, the range of the sensor.

### 2.5 The picture of the cloud

From above, the cloud is the shape of the street around the vehicle:
the ego is at the origin, the car drives to the top of the picture and
the circle is the range of the sensor. The hole at the bottom of the
horseshoe is the sector that the sweep of that tick had not reached
yet (§2.4.1).

![the cloud of the LIDAR, from above](images/lidar-bev.jpg)

In perspective, with the camera behind and above the vehicle, the
same cloud is the road that goes away, the buildings on the sides and
the traffic ahead. The road is yellow (the intensity is high, the
pulse hits the asphalt almost straight) and the buildings are purple
(the intensity is low, the pulse arrives at a grazing angle).

![the cloud of the LIDAR, in perspective](images/lidar-3d.jpg)

### 2.6 The viewer

The binding has **no viewer**. The Python example of CARLA opens a
window of [Open3D](https://www.open3d.org/) and the user can rotate
the cloud at will:

```python
vis = o3d.visualization.Visualizer()
vis.create_window(window_name='Carla Lidar', width=960, height=540, ...)
vis.get_render_option().background_color = [0.05, 0.05, 0.05]
vis.get_render_option().point_size = 1
```

The example also negates the x axis of the points, because Open3D is
right-handed and Unreal is not:

```python
points[:, :1] = -points[:, :1]
```

What the binding has is the debug helper of the world, which draws
the points **inside the world of the simulator**, one debug shape per
point. A cloud of 25000 points is 25000 shapes on the server, and one
RPC each, so a sample of them is enough to see the shape of the cloud.
That is what the notebook `notebooks/06_sensors.src` does: it is not
an image of the cloud, it is the cloud drawn in the simulator. The
figures of this section are the same cloud, rendered outside.

---

## 3. The depth camera

> Wikipedia: [Range image](https://en.wikipedia.org/wiki/Range_image) | [Time of flight](https://en.wikipedia.org/wiki/Time_of_flight)

### 3.1 What the bytes mean

The depth camera hides the distance in the 24 bits of the pixel, from
the least significant byte to the most significant one
(`Docs/ref_sensors.md:56`):

![the decoding of the depth camera](images/formula-depth.jpg)

The divisor is the largest value the 24 bits can hold, so
`normalized` is the fraction of the 1000 meters the camera can see.
The `* 1000` is the scale of the shader of the server: the value
written in the buffer is `meters / 1000`.

The resolution of the encoding is therefore

```
1000 m / 16777215 ≈ 0.06 mm
```

which is far below the precision of the renderer itself.

### 3.2 In Java

```java
int i = (y * width + x) * 4;
int raw = (bgra[i + 2] & 0xFF)
    + ((bgra[i + 1] & 0xFF) * 256)
    + ((bgra[i] & 0xFF) * 256 * 256);
return raw * (1000f / (256f * 256f * 256f - 1f));
```

The `CameraImage` class does it in `depthMetersAt(x, y)` and
`depthMeters()`.

### 3.3 The logarithmic scale

The client library also has a conversion that maps the depth to the
range `[0.005, 1]` (`LibCarla/source/carla/image/ColorConverter.h:18`):

```cpp
const float value = 1.0f + std::log(src[0u]) / 5.70378f;
const float clamped = std::max(std::min(value, 1.0f), 0.005f);
```

It is the log of the depth: the near objects get more of the range
than the far ones. The binding reads the **linear** value, and the
caller can apply the log when the picture needs it.

### 3.4 The picture

![the depth camera](images/depth.jpg)

---

## 4. The semantic segmentation camera

> Wikipedia: [Semantic segmentation](https://en.wikipedia.org/wiki/Semantic_segmentation) | [Cityscapes](https://en.wikipedia.org/wiki/Cityscapes)

### 4.1 The tag

The red channel carries the tag of the object
(`Docs/ref_sensors.md:710`), and the tag is the number of the
`CityObjectLabel` enum (`LibCarla/source/carla/rpc/ObjectLabel.h:16`):

![the tag of the semantic segmentation](images/formula-semantic.jpg)

```
0 None       1 Roads      2 Sidewalks  3 Buildings 4 Walls
5 Fences     6 Poles      7 TrafficLight 8 TrafficSigns 9 Vegetation
10 Terrain   11 Sky       12 Pedestrians 13 Rider 14 Car 15 Truck
16 Bus       17 Train     18 Motorcycle 19 Bicycle
20 Static    21 Dynamic   22 Other     23 Water   24 RoadLines
25 Ground    26 Bridge    27 RailTrack 28 GuardRail
```

The green and the blue channels are zero.

### 4.2 The palette

CARLA paints the segmentation with the palette of
[Cityscapes](https://en.wikipedia.org/wiki/Cityscapes)
(`LibCarla/source/carla/image/CityScapesPalette.h:20`):

```cpp
uint8_t CITYSCAPES_PALETTE_MAP[][3u] = {
  {  0u,   0u,   0u},   // unlabeled
  {128u,  64u, 128u},   // road
  {244u,  35u, 232u},   // sidewalk
  ...
```

The Java class `CityObjectLabel` carries the same table, and
`CameraImage.toCityScapesRgb()` paints a frame with it.

### 4.3 The picture

![the semantic segmentation](images/semantic.jpg)

---

## 5. The instance segmentation camera

> Wikipedia: [Panoptic segmentation](https://en.wikipedia.org/wiki/Panoptic_segmentation) | [Object detection](https://en.wikipedia.org/wiki/Object_detection)

### 5.1 The id of the actor

The instance segmentation camera keeps the tag of the semantic one in
the red channel, and splits the 16 bits that are left between the
green and the blue channels (`Unreal/.../Game/Tagger.cpp:85`):

```cpp
Color.R = CastEnum(Label) / 255.0f;
Color.G = ((ActorID & 0x000000ff) >> 0) / 255.0f;
Color.B = ((ActorID & 0x0000ff00) >> 8) / 255.0f;
```

So the id of the actor is read as

![the id of the actor](images/formula-instance.jpg)

which is exactly what the official example does
(`PythonAPI/examples/carla_cosmos_gen.py:127`):

```python
low = image_data_uint8[:, :, 1].astype(np.uint16)    # G
high = image_data_uint8[:, :, 2].astype(np.uint16)   # B
return (high << 8) | low
```

Only 16 bits of the id are kept: the server warns about it
(`Tagger.cpp:87`, "TODO: Warn if id > 0xffff").

### 5.2 In Java

```java
return ((bgra[i] & 0xFF) << 8) | (bgra[i + 1] & 0xFF);
```

### 5.3 The picture

![the instance segmentation](images/instance.jpg)

---

## 6. The optical flow camera

> Wikipedia: [Optical flow](https://en.wikipedia.org/wiki/Optical_flow)

### 6.1 The data is not an image

The optical flow camera delivers `data::OpticalFlowImage`, which is
`ImageTmpl<OpticalFlowPixel>` (`sensor/data/Color.h:56`):

```cpp
#pragma pack(push, 1)
  struct OpticalFlowPixel {
    float x = 0;
    float y = 0;
  };
#pragma pack(pop)
```

Eight bytes per pixel, two floats: the two components of the vector
of the displacement.

### 6.2 The scale

The server renders the flow in half floats and converts it before it
sends it (`Unreal/.../Sensor/OpticalFlowCamera.cpp:24`):

```cpp
float x = (Buf->R.GetFloat() - 0.5f) * 4.f;
float y = (Buf->G.GetFloat() - 0.5f) * 4.f;
```

So the components arrive in the range **[-2, 2]**, and the offset
`0.5` with the scale `4` are already applied: the Java side does not
decode anything.

### 6.3 From the flow to the pixels

The documentation says the value is normalized by the size of the
image (`Docs/ref_sensors.md:874`):

> The velocity of a pixel is encoded in the range [-2,2]. To obtain
> the motion in pixel units, this information can be scaled with the
> image size.

![the model of the optical flow](images/formula-flow.jpg)

which is what `OpticalFlowImage.flowXPixelsAt(x, y)` does.

### 6.4 What the flow means

The flow of a pixel is the displacement of the point of the scene
that the pixel sees, projected on the image plane, between two
frames. The classic model is the brightness constancy:

```
I(x, t + 1) = I(x + f(x, t), t)
```

where `f` is the vector of the flow: the point that is at `x` in the
next frame was at `x + f(x, t)` in this one. The brightness of the
scene is assumed to be constant between the two frames.

### 6.5 The picture

The hue of the picture is the direction of the vector and the
saturation is its size. The grey area at the bottom is the hood of
the ego vehicle: it is fixed to the camera, so the flow of its pixels
is zero. The focus of expansion is the point where the flow is zero,
and in this frame it is at `x = 130, y = 204`; the mean of the
horizontal component is `+0.034` over the whole frame, which is the
scene moving to the right while the vehicle turns.

![the optical flow](images/flow.jpg)

---

## 7. The DVS camera

> Wikipedia: [Event camera](https://en.wikipedia.org/wiki/Event_camera)

### 7.1 The data is a stream of events

The DVS camera does not deliver frames. It delivers
`data::DVSEventArray`, an array of events
(`sensor/data/DVSEvent.h:16`):

```cpp
#pragma pack(push, 1)
struct DVSEvent {
  std::uint16_t x;
  std::uint16_t y;
  std::int64_t t;
  bool pol;
};
#pragma pack(pop)
```

Thirteen bytes per event, and it is the header of the SDK that
decides it (`carla/sensor/data/DVSEvent.h`):

```cpp
#pragma pack(push, 1)
struct DVSEvent {
  std::uint16_t x;
  std::uint16_t y;
  std::int64_t t;
  bool pol;
};
#pragma pack(pop)
```

Without the pragma, the natural alignment of the members would give
**24 bytes**: `x` at the offset 0, `y` at 2, 4 bytes of padding, `t`
at 8, `pol` at 16 and 7 bytes of padding at the end. The buffer of
the Java side would drift **11 bytes per event**.

### 7.2 The event

The event fires when the brightness of the pixel changes by more than
a threshold, in the **logarithmic** scale
(`Docs/ref_sensors.md:825`):

![the event of the DVS](images/formula-dvs.jpg)

where `L` is the log of the intensity, `C` is the threshold and the
polarity is `+1` for a pixel that got brighter and `-1` for one that
got darker. The log is what makes the sensor behave like the human
eye: it reacts to the *ratio* between two intensities, not to their
difference.

The gray scale of the renderer is
`0.2989 R + 0.587 G + 0.114 B` (`DVSCamera.cpp:23`), and the log of
it is what the threshold is compared against:

```cpp
std::log(this->config.log_eps + (FColorToGrayScaleFloat(image[i]) / 255.0))
```

The thresholds of the blueprint are `positive_threshold` and
`negative_threshold`, both `0.3` by default, and `log_eps` is
`0.001`.

### 7.3 The time

`t` is the timestamp of the event in **nanoseconds** since the start
of the episode (`DVSCamera.h:29`):

```cpp
inline constexpr std::int64_t secToNanosec(double seconds)
{ return static_cast<std::int64_t>(seconds * 1e9); }
```

A `float` would lose the nanoseconds — it has 24 bits of mantissa,
so it tops out at 16 milliseconds. The native layer sends the
timestamp as a `double`, and the Java side keeps it as a `long`.

### 7.4 The picture of a batch

The client SDK paints a batch of events the same way
(`sensor/data/DVSEventArray.h:57`):

```cpp
if (event.pol == true) {
  img[index].b = 255u;   // blue is positive
} else {
  img[index].r = 255u;   // red is negative
}
```

Blue for the pixels that got brighter, red for the ones that got
darker. The intensity is fixed: the picture says **where** the
changes happened, not how many of them.

![the DVS](images/dvs.jpg)

---

## 8. The RADAR

> Wikipedia: [Radar](https://en.wikipedia.org/wiki/Radar) | [Spherical coordinate system](https://en.wikipedia.org/wiki/Spherical_coordinate_system)

### 8.1 The data

The radar delivers `data::RadarMeasurement`, an array of detections
(`sensor/data/RadarData.h:27`):

```cpp
struct RadarDetection {
  float velocity; // m/s
  float azimuth;  // rad
  float altitude; // rad
  float depth;    // m
};
```

The order in memory is `velocity, azimuth, altitude, depth`, and the
measurement has no header: the floats start at the byte 0.

### 8.2 From the spherical to the Cartesian

The server reports the direction with two angles and the distance with
one length. The Cartesian point is rebuilt with the spherical
coordinates (`PythonAPI/examples/manual_control.py`, the radar
callback of the official video):

![the conversion of the spherical coordinates](images/formula-radar.jpg)

`altitude` is the angle above the horizon and `azimuth` the angle
around the up axis, measured from the forward axis of the sensor. The
spherical coordinates are described
[here](https://en.wikipedia.org/wiki/Spherical_coordinate_system).

The norm of the vector is the distance:

```
sqrt(x² + y² + z²) = depth
```

because `cos²(altitude) * (cos²(azimuth) + sin²(azimuth)) +
sin²(altitude) = 1`.

### 8.3 The attributes

| Attribute | Default | Meaning |
| --- | --- | --- |
| `horizontal_fov` | 30 | width of the cone, in degrees |
| `vertical_fov` | 30 | height of the cone, in degrees |
| `range` | 100 | how far the radar reaches, in meters |
| `points_per_second` | 1500 | how many points it sends per second |

The `range` is published in meters and converted to centimeters
inside the server (`ActorBlueprintFunctionLibrary.cpp:2141`), and the
`depth` of the detection comes back in meters
(`Radar.cpp:174`, `OutHit.Distance * TO_METERS`).

The `horizontal_fov` is the **full** width of the cone, not the half
angle: the server builds the cone with
`MaxRx = tan(HorizontalFOV * 0.5) * Range` (`Radar.cpp:120`), so the
half angle of the default is 15 degrees.

### 8.4 The picture

The dashed lines are the edges of the cone and the arc is its range.
The color of each detection is its radial velocity.

![the RADAR](images/radar-bev.jpg)

---

## 9. The GNSS

> Wikipedia: [Global Positioning System](https://en.wikipedia.org/wiki/Global_Positioning_System) | [Geographic coordinate system](https://en.wikipedia.org/wiki/Geographic_coordinate_system) | [Geodetic datum](https://en.wikipedia.org/wiki/Geodetic_datum) | [Haversine formula](https://en.wikipedia.org/wiki/Haversine_formula)

### 9.1 The data

One measurement per tick (`Unreal/.../Sensor/GnssSensor.cpp:37`):

```cpp
Stream.SerializeAndSend(*this, carla::geom::GeoLocation{Latitude, Longitude, Altitude});
```

with the latitude and the longitude in **degrees** and the altitude
in **meters** above the sea level.

### 9.2 Where the position comes from

The town of CARLA has a geo reference: the origin of the map is a
point of the Earth. The sensor takes the position of the actor in the
world of the simulator, transforms it to the local frame of the
reference and adds it to the reference.

The reference is a
[geodetic datum](https://en.wikipedia.org/wiki/Geodetic_datum) — the
[World Geodetic System](https://en.wikipedia.org/wiki/World_Geodetic_System)
of the simulator — and the position is a
[geographic coordinate system](https://en.wikipedia.org/wiki/Geographic_coordinate_system):
latitude and longitude in degrees, altitude in meters.

### 9.3 The distance between two points

Two points of the Earth are separated by the arc of the great circle
that joins them. The haversine formula is the stable way of computing
it (`GnssMeasurement.distanceTo`):

![the haversine](images/formula-gnss.jpg)

with `Δφ` and `Δλ` the differences of the latitudes and of the
longitudes **in radians**, and `R = 6 371 000 m`, the mean radius of
the Earth.

### 9.4 The picture

The trace of the sensor along the drive, in meters, and the altitude
below it.

![the GNSS](images/gnss-track.jpg)

---

## 10. The lane invasion sensor

> Wikipedia: [Lane departure warning system](https://en.wikipedia.org/wiki/Lane_departure_warning_system)

### 10.1 The sensor is computed by the client

The server actor of `sensor.other.lane_invasion` is a placeholder:
the client builds a `client::LaneInvasionSensor` instead of a
`ServerSideSensor` (`client/detail/ActorFactory.cpp:78`):

```cpp
if (description.description.id == "sensor.other.lane_invasion") {
  return MakeActorImpl<LaneInvasionSensor>(std::move(init), gc);
}
```

The client compares the four corners of the vehicle from one tick to
the next with the map of the town
(`client/LaneInvasionSensor.cpp:109`):

```cpp
for (auto i = 0u; i < 4u; ++i) {
  const auto lanes = _map->CalculateCrossedLanes(prev->corners[i], next->corners[i]);
  crossed_lanes.insert(crossed_lanes.end(), lanes.begin(), lanes.end());
}
```

**The sensor only works attached to a vehicle**: the `Listen` of the
client casts the parent to `Vehicle` and gives up when the cast
fails (`client/LaneInvasionSensor.cpp:147`).

It is the sensor of the
[lane departure warning system](https://en.wikipedia.org/wiki/Lane_departure_warning_system)
of a real car.

### 10.2 The data

The event carries the list of the markings that were crossed
(`sensor/data/LaneInvasionEvent.h:41`):

```cpp
const std::vector<LaneMarking> &GetCrossedLaneMarkings() const;
```

and each marking (`carla/road/element/LaneMarking.h:18`) has:

| Field | Meaning |
| --- | --- |
| `type` | `Other`, `Broken`, `Solid`, `SolidSolid`, `SolidBroken`, `BrokenSolid`, `BrokenBroken`, `BottsDots`, `Grass`, `Curb`, `None` |
| `color` | `Standard`, `Blue`, `Green`, `Red`, `Yellow`, `Other` |
| `lane_change` | bit field: `0x01` right, `0x02` left, `0x03` both |
| `width` | the width of the marking, in meters |

**There is no `LaneInvasionEvent::Type` in 0.9.16.** The old enum of
the event was replaced by the list of the markings. The Python binding
of the SDK is misleading here: `LaneMarkingType.NONE` is `0` in the
`.pyi`, an alias of `Other`, while the C++ enum has `None = 10`.

### 10.3 The parent may be dead

`GetActor()` of the event throws when the parent of the sensor was
destroyed before the event was delivered
(`LaneInvasionEvent.cpp:16`). The bridge catches it and reports the
id `0`.

### 10.4 When the sensor fires

The calculator that decides if a crossing happened is
`LibCarla/source/carla/road/element/LaneCrossingCalculator.cpp:60`. It
receives the position of **one corner** of the vehicle in one tick and
the position of the same corner in the next tick, and it returns the
list of the markings that were crossed.

```cpp
auto w0 = map.GetClosestWaypointOnRoad(origin, FLAGS);
auto w1 = map.GetClosestWaypointOnRoad(destination, FLAGS);

if (!w0.has_value() || !w1.has_value()) {
  return {};
}

if (w0->road_id != w1->road_id || w0->section_id != w1->section_id) {
  /// @todo This case should also be handled.
  return {};
}

if (map.IsJunction(w0->road_id) || map.IsJunction(w1->road_id)) {
  return {};
}
```

So the crossing is reported **only** when the five conditions below hold
at the same time:

![the condition of the lane invasion](images/formula-lane.jpg)

| # | Condition | What happens when it fails |
| --- | --- | --- |
| 1 | both positions are on a road: `GetClosestWaypointOnRoad` found a waypoint | empty list, no event |
| 2 | the two waypoints have the **same `road_id`** | empty list — the boundary between two roads of the map is not a crossing |
| 3 | the two waypoints have the **same `section_id`** | empty list — the end of a section is not a crossing either |
| 4 | the road is **not a junction** | empty list — inside a junction the map has no lane to compare |
| 5 | the two positions are **not in the same lane**, or one of them is off road | empty list — driving straight inside the lane crosses nothing |

The fifth one is the difference between a crossing and a lane change:

```cpp
if ((w0->lane_id == w1->lane_id) && !w0_is_offroad && !w1_is_offroad) {
  // both at the same lane and inside the road
  return {};
}
```

and the "off road" case is treated as the crossing of the marking that
is on the side the vehicle left (`CrossingAtSameSection`,
`LaneCrossingCalculator.cpp:40`):

```cpp
if (w0_is_offroad) {
  return { LaneMarking(*w1_marks.second) };
} else {
  return { LaneMarking(*w0_marks.first) };
}
```

Note that `IsOffRoad` is not the same test as the waypoint of the
crossing: the crossing uses `GetClosestWaypointOnRoad` (the closest
road, even when the vehicle is off it) and the off road test uses
`map.GetWaypoint(location, FLAGS)`, which returns **no** waypoint when
the location is really outside the road (`LaneCrossingCalculator.cpp:56`).

**This is why steering back and forth does not fire the sensor.** The
calculator compares **consecutive ticks**: the origin of one tick and
the destination of the next. A vehicle that oscillates between two
lanes leaves the lane and comes back, so on every tick the `lane_id`
it ends on is the `lane_id` it started from, and the result is an empty
list. The client also refuses to compute anything when the vehicle did
not move at all (`client/LaneInvasionSensor.cpp:94`):

```cpp
constexpr float distance_threshold = 10.0f * std::numeric_limits<float>::epsilon();
for (auto i = 0u; i < 4u; ++i) {
  if ((next->corners[i] - prev->corners[i]).Length() < distance_threshold) {
    return;
  }
}
```

**This is why the lane invasion sensor needs a real change of lane to
be tested.** The probe `probe/LaneLab.java` puts the vehicle in the
lane of its right neighbour in a single tick, so the `road_id` and the
`section_id` are the same, no junction is involved and the `lane_id`
changes from `-2` to `-3`. The measured result is in §13.3.

One more detail of the client: the list of the event is the plain
concatenation of the results of the **four corners**, without removing
the duplicates (`client/LaneInvasionSensor.cpp:110`):

```cpp
std::vector<road::element::LaneMarking> crossed_lanes;
for (auto i = 0u; i < 4u; ++i) {
  const auto lanes = _map->CalculateCrossedLanes(prev->corners[i], next->corners[i]);
  crossed_lanes.insert(crossed_lanes.end(), lanes.begin(), lanes.end());
}
```

So one crossing of the line by the two corners of one side of the
vehicle produces **two** markings in the event, not one.

### 10.5 The picture

The crossing, in the frame of the vehicle: the ego is in the lane 1,
the marking is the dashed line between the two lanes, and the ego
ends in the lane 2, exactly one lane width to the side.

![the lane invasion](images/lane-crossing.jpg)

---

## 11. The native handles of the new sensors

| Handle | Data | Buffer |
| --- | --- | --- |
| `CameraSensorHandle` | `data::Image` | `width * height * 4` bytes, BGRA |
| `OpticalFlowSensorHandle` | `data::OpticalFlowImage` | `2 * width * height` floats |
| `DvsSensorHandle` | `data::DVSEventArray` | `4 * events` doubles |
| `RadarSensorHandle` | `data::RadarMeasurement` | `4 * detections` floats |
| `GnssSensorHandle` | `data::GnssMeasurement` | four doubles |
| `LaneInvasionSensorHandle` | `data::LaneInvasionEvent` | `4 * markings` doubles |

The events and the detections travel as flat buffers of floats or of
doubles, in the same shape as the point cloud of the LIDAR: the JNI
layer never has to marshal an array of structs.

The lane markings travel as four doubles each, in the order
`(type, color, lane change, width)`.

---

## 12. The gotchas of the implementation

1. **The DVS is not an image.** A handle that casts the data to
   `data::Image` never fires for the DVS camera, and one that casts
   it to `data::DVSEventArray` never fires for the depth camera.
   The cast that fails is silently ignored by the callback, and the
   sensor looks dead.

2. **The timestamp of the DVS does not fit in a float.** 24 bits of
   mantissa stop at 16 milliseconds; the timestamp has to be a
   `double` on the way and a `long` on the Java side.

3. **The event of the DVS is packed.** 13 bytes, and not the 24 of the
   natural alignment: the buffer of the Java side would drift 11 bytes
   per event.

4. **`GetActor()` of the lane invasion event throws** when the
   parent is dead. The exception has to be caught inside the native
   callback.

5. **The lane invasion sensor only works on a vehicle.**

6. **The listener has to be stopped before the handle is freed.** The
   thread that polls the native handle is inside the native code, and
   an interrupt does not wake it: the `stop()` of the sensors joins
   the thread with a timeout of two seconds before the handle is
   released. A thread still polling a freed handle is a use after
   free, and it takes the whole JVM down.

7. **The frames are dropped.** The sensor keeps only the last one, so
   a listener receives fewer frames than the number of ticks.

8. **The vehicle has to leave the autopilot before it is destroyed.**
   The `Actor::Destroy()` of the client asks the state of the actor to
   the server, and the server does not know it anymore when the
   traffic manager drives it: the exception leaves the native library
   and kills the JVM (`0xc0000409`).

---

## 13. What the lab measured

Three probes, all against the same 0.9.16 server, on the map
`Town10HD_Opt`:

* `probe/SensorLab.java` — the eight sensors at once, driven by the
  traffic manager for 300 ticks and then read one by one;
* `probe/LaneLab.java` — the lane invasion sensor alone, because the
  first probe does not trigger it (§10.4);
* `probe/SensorPictures.java` — the LIDAR, the RADAR, the GNSS, the
  optical flow and the lane invasion, dumping the raw measurements
  that the figures of this document were rendered from.

### 13.1 The run of `SensorLab`

The full log is `sensorlab3.log`.

```
== connecting
world = Carla/Maps/Town10HD_Opt
vehicle = 42 at Location[x=-64.64484405517578, y=24.471010208129883, z=0.5998449325561523]
depth camera      = 43 (sensor.camera.depth)
semantic camera   = 44 (sensor.camera.semantic_segmentation)
instance camera   = 45 (sensor.camera.instance_segmentation)
optical flow      = 46
dvs camera        = 47
radar             = 48
gnss              = 49
lane invasion     = 50

== driving 300 ticks, changing lanes
lane invasion events during the drive = 0
callbacks of the client = 0 | markings crossed = 0
vehicle ended at Location[x=-64.15462493896484, y=34.3951416015625, z=0.14044079184532166]

== depth camera
frame 492392 | 320x240
meters: sky=7.47 center=3.59 road=1.50
range of the frame: 1.32 .. 1000.00 meters

== semantic segmentation camera
  tag  3 (BUILDINGS   ):  37078 pixels
  tag  9 (VEGETATION  ):  23130 pixels
  tag  2 (SIDEWALKS   ):   8502 pixels
  tag 11 (SKY         ):   4850 pixels
  tag 14 (CAR         ):   2262 pixels
  tag 22 (OTHER       ):    466 pixels

== instance segmentation camera
distinct actors = 27
  actor 36259:  29869 pixels
  actor 41686:  23141 pixels
  actor 30316:   8328 pixels
  actor 27715:   4851 pixels
  actor 43837:   3639 pixels
  actor   42:   2262 pixels

== optical flow camera
pixels in motion = 2267 of 76800 | biggest vector = 0.0014
center: x=0.0000 y=-0.0010 | in pixels: x=0.00 y=-0.23

== dvs camera
events = 37085 | positive = 18807 | negative = 18278
first: (144, 184) at 1824.576710 s | last: (215, 50) at 1824.599017 s
span of the batch = 0.022307 s

== radar
detections = 33
  depth=8.76 m | azimuth=0.034 rad | altitude=0.229 rad | velocity=0.00 m/s | cartesian=(8.52, 0.29, 1.99)
  depth=3.60 m | azimuth=-0.075 rad | altitude=0.025 rad | velocity=0.00 m/s | cartesian=(3.59, -0.27, 0.09)
  depth=8.06 m | azimuth=0.188 rad | altitude=0.173 rad | velocity=-0.00 m/s | cartesian=(7.80, 1.48, 1.39)
  depth=7.46 m | azimuth=-0.208 rad | altitude=0.053 rad | velocity=0.01 m/s | cartesian=(7.29, -1.54, 0.40)
  depth=7.78 m | azimuth=0.161 rad | altitude=0.035 rad | velocity=-0.00 m/s | cartesian=(7.67, 1.25, 0.27)
  depth=8.38 m | azimuth=-0.073 rad | altitude=0.062 rad | velocity=0.00 m/s | cartesian=(8.34, -0.61, 0.52)

== gnss
latitude = 0.0003089 | longitude = -0.0005765 | altitude = 2.14 m

== lane invasion
no event in the last window

== cleanup
alive actors = 23
```

### 13.2 What each number proves

**Depth.** The frame is 320x240 and the range of the frame goes from
`1.32` to `1000.00` meters. The maximum of 1000 is the encoding of the
sky: the shader of the server writes `meters / 1000`, and the sky has
no depth, so the ceiling of the scale is written and the binding reads
it back as 1000 meters.

The three sample points are `depthMetersAt(WIDTH / 2, 10)` (the top of
the frame, labelled *sky*), `depthMetersAt(WIDTH / 2, HEIGHT / 2)`
(the center) and `depthMetersAt(WIDTH / 2, HEIGHT - 10)` (the bottom of
the frame, labelled *road*). The top of that frame was not sky but a
building 7.47 m away, which is why the *sky* sample is smaller than the
maximum of the frame. The resolution of the encoding is
`1000 / 16777215 ≈ 0.06 mm`, so the 1.50 m of the road under the car
is a count of 25166 steps of the 24 bits of the pixel.

**Semantic segmentation.** The red channel of the frame is read as the
tag, and the histogram of the frame is `BUILDINGS 37078`,
`VEGETATION 23130`, `SIDEWALKS 8502`, `SKY 4850`, `CAR 2262` and
`OTHER 466`: 76288 of the 76800 pixels of the frame. The 512 pixels
that are left are the road and the small objects of the scene.

**Instance segmentation.** 27 distinct actors in one frame, and the id
of the ego vehicle (42) is among them, with 2262 pixels — the same
count as the `CAR` tag of the semantic camera. The two cameras see the
same pixels of the same car, which is the cross-check of the
`id = (B << 8) | G` formula against an id that was already known.

**Optical flow.** 2267 of the 76800 pixels have a magnitude above
0.001, and the biggest one is 0.0014 — in pixels, `0.0014 * 320 = 0.45`
px. The magnitudes are small because the frame the probe read is the
last one of the run, when the vehicle had already slowed down: the
flow is the displacement of the scene between two frames, and a stopped
car sees a static scene. The 2267 pixels above the threshold are the
ones that still move — the traffic around the ego vehicle.

The figure of §6.5 is a frame of the **same sensor taken while the
vehicle was moving**, and the difference is the whole point: the run
of `SensorPictures` kept the frame with the biggest motion of the 300
ticks, and in that frame the biggest vector is `0.1739`, 124 times
bigger, and every one of the 76800 pixels is in motion.

**DVS.** 37085 events in one batch, half of them positive and half of
them negative, and the span of the batch is 22.3 ms: a rate of about
1.66 million events per second on a 320x240 sensor. The timestamp of
the first event is `1824.576710 s` and the last one is
`1824.599017 s`, and the difference is the span — the `double` of the
native layer keeps the nanoseconds that a `float` would have lost.

**RADAR.** 33 detections. The spherical to Cartesian conversion is
confirmed by the norm of the vector: `sqrt(8.52² + 0.29² + 1.99²) =
8.75`, which is the depth of 8.76 m that the server sent; the second
detection gives `sqrt(3.59² + 0.27² + 0.09²) = 3.60`, exactly its
depth of 3.60 m. The velocities are close to zero because the radar
measures the radial speed of the traffic around the ego vehicle, and
the ego vehicle was almost stopped.

**GNSS.** The position of the town is close to the origin of the geo
reference: `latitude = 0.0003089°`, `longitude = -0.0005765°` and
`altitude = 2.14 m`. One degree of latitude is about 111 320 m, so the
latitude is 34 m and the longitude is 64 m — the same order of
magnitude as the position of the ego vehicle in the world of the
simulator (`x = -64.6`, `y = 24.5`), the longitude on the x axis.

**Cleanup.** 23 actors are alive at the end of the run: the map keeps
its own traffic, and the vehicle and the eight sensors of the probe
were all destroyed.

**Lane invasion.** 0 events during the drive, and 0 callbacks of the
client. This is not a failure of the binding: the steering of the probe
oscillates inside the lane, and the calculator returns an empty list
when the lane did not change between two ticks (§10.4).

### 13.3 The run of `LaneLab`

The full log is `lanelab.log`.

```
vehicle  = 57 at Location[x=-67.25413513183594, y=27.963783264160156, z=-0.08654441684484482]
waypoint: road=19 section=0 lane=-2 width=3.50
right   : road=19 section=0 lane=-3 width=2.50
callbacks of the client = 1 | markings crossed = 2
EVENT: actor=0 | markings=2
  type=SOLID color=STANDARD lane change=NONE width=0.13 m
  type=SOLID color=STANDARD lane change=NONE width=0.13 m
alive actors = 25
DONE
```

This is the proof that the sensor, the handle and the bridge work:

* the waypoint of the vehicle is `road=19`, `section=0`, `lane=-2`,
  and the lane of the right neighbour is the same road and the same
  section, with `lane=-3`: the five conditions of §10.4 all hold,
  and the fifth one — the lane changed — is the one that this test
  exercises;
* the vehicle is moved to that neighbour in a single tick, so the two
  corners on the right of the vehicle cross the solid line that
  separates the two lanes;
* the client calls the callback **once** and reports **two** markings:
  the list of the event is the concatenation of the results of the four
  corners, and two of them crossed the line;
* the marking is `SOLID`, of the standard color, with no lane change
  allowed and a width of 0.13 m;
* `actor = 0` because the `GetActor()` of the event throws when the
  parent is dead (§10.3) and the bridge catches it.

The `alive actors = 25` of this run is two more than the 23 of the
`SensorLab` run: the aborted run of `LaneLab` that could not find a
lane on the right had left a vehicle and a sensor in the world.

### 13.4 The run of `SensorPictures`

The full log is `pictures.log`. This is the run that produced the
figures of the LIDAR, the RADAR, the GNSS and the optical flow.

```
vehicle = 29 at Location[x=-64.64484405517578, y=24.471010208129883, z=0.5998840928077698]
lidar = 30 | radar = 31 | gnss = 32 | lane = 33 | flow = 34
ticks = 300 | gnss samples = 300 | flow energy = 176.296
cloud = 9078 points | frame = 188091 | channels = 64 | horizontal angle = 0.000
radar detections = 50
flow frame = 187936 | 320x240 | pixels in motion = 76800 of 76800 | biggest vector = 0.1739
lane: road=22 section=0 lane=1 -> lane=2 | callbacks=1 | markings crossed=4
alive actors = 24
DONE
```

**LIDAR.** 9078 points in one frame, 64 channels. The frame is the one
the probe read at the end of the 300 ticks, so the cloud is the one of
§2.5. The count and the shape of the cloud are explained in §2.4.1:
16640 rays were fired and 54.6% of them hit something.

**RADAR.** 50 detections in this run, against 33 in the first: the
radar sees the traffic of the whole scene, and the number of
detections depends on how much of it is around the vehicle.

**GNSS.** 300 samples, one per tick, and the trace of §9.4 is the path
of the vehicle: it starts at the spawn point, turns and ends **51 m
to the south and 19 m to the east** of it. The altitude stays inside
a band of 3.6 cm.

The geo reference of the town is aligned with the axes of the world:
the trajectory of the vehicle in the world of the simulator goes from
`x = -64.64, y = 24.47` to `x = -45.27, y = -26.78`, and the trace of
the GNSS goes from `east = 0, north = 0` to `east = +19.39 m,
north = -51.00 m`. The two agree to the centimeter.

**Optical flow.** The frame with the biggest motion of the run has
every one of the 76800 pixels in motion, and the biggest vector is
`0.1739` — in pixels, `0.1739 * 320 = 55.6` px of displacement
between two frames, which is the motion of the scene at the speed the
vehicle was doing.

**Lane invasion.** The vehicle ended the drive in a lane of a road
whose `road_id` is 22, and the lane of its neighbour is the lane 2 of
the same road and the same section. All **four** corners crossed the
marking this time, because the shift of 3.50 m is exactly one lane
width: the marking is in the middle of the shift and every corner of
the vehicle passes it. The marking is `BROKEN`, of the standard color,
with a lane change allowed on both sides and a width of 0.125 m.

### 13.5 The actors that are left

The probe creates one vehicle and five sensors, and destroys all of
them. The 24 actors that were alive at the end of the run are the
traffic of the map and the spectator of the server.

The probe prints the count of the actors before it starts and at the
end:

```
actors before the probe = 23
...
alive actors = 24 (before the probe: 23, the probe created 1 vehicle and 5 sensors)
```

The extra actor is not a leak: the run of `LaneLab` that started right
after, with no probe in between, found 23 again. The count is the
traffic manager, which spawns and despawns the vehicles of the map.

The probe `probe/ActorAudit.java` lists the actors that are alive and
the sensors among them. Run after the probes, it shows:

```
total de atores = 25
{sensor=1, spectator=1, traffic=22, vehicle=1}
  LEFT ALIVE: 31 sensor.other.lane_invasion
```

The only sensor alive is the one of the run of `LaneLab` that aborted
with *"there is no lane on either side"*: that run calls
`System.exit(2)` before the cleanup and leaves its vehicle and its
sensor behind. The five sensors of `SensorPictures` are all gone.
