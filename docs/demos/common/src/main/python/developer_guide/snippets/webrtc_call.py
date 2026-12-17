# Python twin of webrtc-call.
from java.com.codename1.io import Log
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.webrtc import IceServer, PeerConnection, PeerConnectionConfig, VideoView, WebRtc


def snippet(form, signalling):
    # tag::webrtc-call[]
    pc = None

    class _Listener(PeerConnection.Listener):
        def iceCandidate(self, connection, candidate):
            signalling.send(candidate)

        def stateChanged(self, connection, state):
            if state == PeerConnection.FAILED:
                Log.p("No path to the other side")

        def remoteTrack(self, connection, track):
            if track.isVideo():
                remoteView = VideoView(track, False)
                form.add(BorderLayout.CENTER, remoteView)
                form.revalidate()

    def on_media(media):
        nonlocal pc
        config = (PeerConnectionConfig()
                .addIceServer(IceServer.stun("stun:stun.example.com:3478"))
                .addIceServer(IceServer(["turn:turn.example.com:3478"],
                        "username", "credential")))
        pc = WebRtc.createPeerConnection(config, _Listener())
        pc.addTrack(media.getAudio())
        pc.addTrack(media.getVideo())
        form.add(BorderLayout.SOUTH, VideoView(media.getVideo(), True))

        def on_offer(offer):
            def on_done(done):
                signalling.send(offer)
            pc.setLocalDescription(offer).ready(on_done)

        pc.createOffer().ready(on_offer)

    if not WebRtc.isSupported():
        return None
    WebRtc.openUserMedia(True, True, True).ready(on_media)
    # end::webrtc-call[]
    return pc
