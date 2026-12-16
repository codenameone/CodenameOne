# com.codename1.camera

Public API in `com.codename1.camera` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Camera | camera, CameraX, AVCaptureSession, camera preview, take photo in app, camera frames | com.codename1.camera.Camera | Entry point for the low-level cross-platform camera API. | 
CameraFacing |  | com.codename1.camera.CameraFacing | Direction a camera faces relative to the device screen. | 
CameraFrame |  | com.codename1.camera.CameraFrame | A single frame delivered to a FrameListener. | 
CameraInfo |  | com.codename1.camera.CameraInfo | Describes a physical camera available on the device. | 
CameraSession |  | com.codename1.camera.CameraSession | Active camera session. | 
CameraSessionOptions |  | com.codename1.camera.CameraSessionOptions | Configuration for a CameraSession. | 
CameraView | camera preview view, live camera feed, viewfinder | com.codename1.camera.CameraView | Component that renders a live camera preview. | 
CapturedPhoto |  | com.codename1.camera.CapturedPhoto | Result of a still-photo capture via CameraSession#takePhoto(). | 
com.codename1.camera |  | com.codename1.camera | Session based camera API for live preview, photo capture and video recording. | 
FlashMode |  | com.codename1.camera.FlashMode | Flash behavior for still capture or continuous illumination. | 
FrameFormat |  | com.codename1.camera.FrameFormat | Pixel format requested for CameraFrame data delivered to a FrameListener. | 
FrameListener |  | com.codename1.camera.FrameListener | Receives camera frames from an active CameraSession. | 
PhotoCaptureOptions |  | com.codename1.camera.PhotoCaptureOptions | Per-capture options for CameraSession#takePhoto(PhotoCaptureOptions). | 
ScaleType |  | com.codename1.camera.ScaleType | How the live preview from a CameraView is fitted inside its component bounds. | 
VideoRecording |  | com.codename1.camera.VideoRecording | Handle for an in-progress video recording started via CameraSession#startVideoRecording(String). | 
