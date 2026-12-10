# com.codename1.webrtc

Public API in `com.codename1.webrtc` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.webrtc |  | com.codename1.webrtc | Real-time audio and video calls between devices: WebRTC. | 
com.codename1.webrtc.spi |  | com.codename1.webrtc.spi | The port side of com.codename1.webrtc. | 
IceCandidate |  | com.codename1.webrtc.IceCandidate | A network path one side found to itself, to be tried by the other side. | 
IceServer |  | com.codename1.webrtc.IceServer | A STUN or TURN server a PeerConnection may use to find a path to the other side. | 
LocalMedia |  | com.codename1.webrtc.LocalMedia | The camera and microphone this device opened with WebRtc#openUserMedia(boolean, boolean, boolean). | 
MediaTrack |  | com.codename1.webrtc.MediaTrack | One stream of audio or video: the local camera or microphone, or what arrives from the other side. | 
PeerConnection |  | com.codename1.webrtc.PeerConnection | One end of a call: the media this device sends, what it receives, and the network path between the two. | 
PeerConnectionConfig |  | com.codename1.webrtc.PeerConnectionConfig | How a PeerConnection looks for a path to the other side. | 
SessionDescription |  | com.codename1.webrtc.SessionDescription | One side's description of a session -- the codecs, the media and the transport keys -- in SDP. | 
VideoView |  | com.codename1.webrtc.VideoView | Draws a video track: the local camera's preview or the other side's picture. | 
WebRtc | WebRTC, video call, voice call, peer to peer video, flutter_webrtc | com.codename1.webrtc.WebRtc | Real-time audio and video between two devices: the entry point of the package. | 
WebRtcBridge |  | com.codename1.webrtc.spi.WebRtcBridge | Internal service-provider interface a port implements to carry the com.codename1.webrtc API onto its native WebRTC stack: Google's org.webrtc on Android, the WebRTC framework on iOS, the browser's RTCPeerConnection in... | 
