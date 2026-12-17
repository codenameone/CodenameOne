# Python twin of webrtc-restart (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.webrtc import PeerConnection


def restart(pc, state, signalling):
    # tag::webrtc-restart[]
    if PeerConnection.FAILED == state:
        pc.restartIce()

        def on_offer(offer):
            def on_local_set(done):
                signalling.send(offer)

            pc.setLocalDescription(offer).ready(on_local_set)

        pc.createOffer().ready(on_offer)
    # end::webrtc-restart[]
