# Python twin of webrtc-candidate (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.webrtc import IceCandidate


def candidate(pc, sdpMid, sdpMLineIndex, sdp):
    # tag::webrtc-candidate[]
    pc.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, sdp))
    # end::webrtc-candidate[]
