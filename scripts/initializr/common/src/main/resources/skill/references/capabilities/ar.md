# com.codename1.ar

Public API in `com.codename1.ar` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AR | augmented reality, ARKit, ARCore, AR view | com.codename1.ar.AR | Entry point for the cross-platform augmented reality API. | 
ARAnchor |  | com.codename1.ar.ARAnchor | A fixed position and orientation in the real world that the AR session keeps tracking as its understanding of the environment improves. | 
ARAnchorEvent |  | com.codename1.ar.ARAnchorEvent | Describes a change to an ARAnchor, delivered to ARAnchorListeners on the EDT. | 
ARAnchorListener |  | com.codename1.ar.ARAnchorListener | Observes anchor changes, including platform-recognized images and faces. | 
ARCapabilities |  | com.codename1.ar.ARCapabilities | Describes which AR features the current device supports. | 
ARFaceAnchor |  | com.codename1.ar.ARFaceAnchor | An anchor tracking a face in a ARTrackingMode#FACE session. | 
ARFaceRegion |  | com.codename1.ar.ARFaceRegion | Named face regions whose poses can be queried from an ARFaceAnchor. | 
ARHitResult |  | com.codename1.ar.ARHitResult | One intersection returned by ARSession#hitTest(float, float): the world pose where the ray from the screen point met real-world geometry. | 
ARImageAnchor |  | com.codename1.ar.ARImageAnchor | An anchor tracking a recognized ARReferenceImage in the real world. | 
ARLightEstimate |  | com.codename1.ar.ARLightEstimate | An estimate of the real-world lighting around the device, used to shade virtual content so it blends with the camera image. | 
ARModel |  | com.codename1.ar.ARModel | The renderable content of an ARNode: geometry plus an optional base-color texture or solid color. | 
ARNode |  | com.codename1.ar.ARNode | A node in the small scene graph rendered at an ARAnchor. | 
ARPlane |  | com.codename1.ar.ARPlane | A real-world surface detected by the AR session, such as a floor, table or wall. | 
ARPlaneDetection |  | com.codename1.ar.ARPlaneDetection | Which real-world surface orientations an ARSession should detect and report as ARPlanes. | 
ARPlaneEvent |  | com.codename1.ar.ARPlaneEvent | Describes a change to a detected ARPlane, delivered to ARPlaneListeners on the EDT. | 
ARPlaneListener |  | com.codename1.ar.ARPlaneListener | Observes plane detection. | 
ARPose |  | com.codename1.ar.ARPose | An immutable rigid transform - a rotation followed by a translation - that positions something in AR world space. | 
ARReferenceImage |  | com.codename1.ar.ARReferenceImage | A 2D image the AR session should recognize in the real world - a poster, a game board, a product label. | 
ARSession |  | com.codename1.ar.ARSession | Active augmented reality session. | 
ARSessionOptions |  | com.codename1.ar.ARSessionOptions | Configuration for an ARSession. | 
ARTrackingFailureReason |  | com.codename1.ar.ARTrackingFailureReason | Why an ARSession reports ARTrackingState#LIMITED or ARTrackingState#NOT_TRACKING. | 
ARTrackingListener |  | com.codename1.ar.ARTrackingListener | Observes changes to a session's overall tracking quality. | 
ARTrackingMode |  | com.codename1.ar.ARTrackingMode | The tracking configuration of an ARSession. | 
ARTrackingState |  | com.codename1.ar.ARTrackingState | The quality of pose tracking for an ARSession or an individual trackable such as an ARAnchor or ARPlane. | 
ARView |  | com.codename1.ar.ARView | Component that renders the AR camera image composited with the session's anchored 3D content. | 
com.codename1.ar |  | com.codename1.ar | Cross-platform augmented reality: world tracking, plane detection, hit testing, anchors, 3D content placement, light estimation, image tracking and face tracking, backed by ARKit on iOS and ARCore on Android. | 
