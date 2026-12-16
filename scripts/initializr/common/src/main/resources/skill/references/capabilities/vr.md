# com.codename1.vr

Public API in `com.codename1.vr` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.vr |  | com.codename1.vr | Virtual reality and 360 media built entirely on the portable com.codename1.gpu pipeline and com.codename1.sensors motion sensors - no platform SDK dependency, so everything here runs wherever Display#isGpuSupported()... | 
HeadTracker |  | com.codename1.vr.HeadTracker | Tracks the device orientation for VR by feeding the motion sensors (gyroscope, accelerometer and magnetometer through com.codename1.sensors.MotionSensorManager) into an OrientationFilter. | 
Media360View |  | com.codename1.vr.Media360View | A 360 degree panorama viewer: renders an equirectangular image onto the inside of a sphere with drag-to-look navigation and optional gyroscope look. | 
OrientationFilter |  | com.codename1.vr.OrientationFilter | Deterministic complementary sensor-fusion filter that turns raw gyroscope, accelerometer and magnetometer readings into a device orientation quaternion. | 
TextureSource |  | com.codename1.vr.TextureSource | Supplies and updates the texture rendered by a Media360View, enabling dynamic content such as procedural animations - and, once a platform path from media frames to GPU textures exists, 360 video. | 
VRCameraRig |  | com.codename1.vr.VRCameraRig | Computes per-eye cameras for stereo rendering: a head position and orientation plus a VRSettings interpupillary distance yield a com.codename1.gpu.Camera per VREye. | 
VREye |  | com.codename1.vr.VREye | Identifies which eye a VRRenderer frame is being rendered for. | 
VRRenderer |  | com.codename1.vr.VRRenderer | Application supplied callback that draws the scene for a VRView. | 
VRSettings |  | com.codename1.vr.VRSettings | Configuration for a VRView. | 
VRView | VR, virtual reality, 360 video, cardboard | com.codename1.vr.VRView | Component that renders an application scene in virtual reality: stereo side-by-side per-eye views with sensor-fusion head tracking, built entirely on the portable com.codename1.gpu pipeline so it works on every platfo... | 
