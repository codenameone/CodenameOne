"""Voice at an online table: one WebRTC connection to every other person
there, audio only, the way friends talk across a real table.

The server relays the handshake over the table socket and reads none of it;
the sound flows between the phones. Peers are named by **seat**, both ways,
so no account name reaches another phone. Of any two people, the one in the
lower seat makes the offer: everyone says hello to every seat once the
microphone is open, and a hello from a higher seat is answered with an offer,
one from a lower seat with a hello back. Bots never answer.

Where the platform has no WebRTC (the simulator, a browser build) or the
microphone is refused, the table plays on in silence.

``out`` is a callable ``(seat, kind, data)`` that sends one handshake
message to the person at a server seat."""
from java.com.codename1.io import Log
from java.com.codename1.webrtc import (IceCandidate, PeerConnection, PeerConnectionConfig,
                                       SessionDescription, WebRtc)

SEATS = 6


def available():
    """Whether this platform can talk at all."""
    return WebRtc.isSupported()


def _failed(why):
    Log.e(why)


def _candidate(data):
    a = data.find("\t")
    b = -1 if a < 0 else data.find("\t", a + 1)
    if b < 0:
        return None
    mid = data[:a]
    try:
        index = int(data[a + 1:b])
    except ValueError:
        return None
    return IceCandidate(None if len(mid) == 0 else mid, index, data[b + 1:])


class _Peer(PeerConnection.Listener):
    def __init__(self, voice, seat):
        self._voice = voice
        self._seat = seat

    def iceCandidate(self, connection, c):
        mid = c.getSdpMid()
        self._voice._out(self._seat, "ice", ("" if mid is None else mid) + "\t"
                         + str(c.getSdpMLineIndex()) + "\t" + c.getCandidate())

    def stateChanged(self, connection, state):
        if PeerConnection.FAILED == state:
            self._voice._drop(self._seat)

    def remoteTrack(self, connection, track):
        # Audio plays by itself once it arrives; there is nothing to show.
        pass


class Voice:
    def __init__(self, out):
        self._out = out
        self._peers = [None] * SEATS
        self._remoteSet = [False] * SEATS
        self._early = [[] for _ in range(SEATS)]
        self._media = None
        self._me = -1
        self._muted = False
        self._closed = False

    def start(self, seat):
        """Opens the microphone and says hello from server seat ``seat``."""
        if self._me >= 0 or self._closed or not available():
            return
        self._me = seat

        def opened(media):
            if self._closed:
                media.release()
                return
            self._media = media
            self._applyMute()
            WebRtc.setSpeakerphone(True)
            for s in range(SEATS):
                if s != self._me:
                    self._out(s, "hello", "")

        WebRtc.openUserMedia(True, False, True).ready(opened).except_(
            lambda refused: Log.p("Voice: no microphone, " + str(refused)))

    def isMuted(self):
        return self._muted

    def setMuted(self, muted):
        self._muted = muted
        self._applyMute()

    def _applyMute(self):
        if self._media is not None and self._media.getAudio() is not None:
            self._media.getAudio().setEnabled(not self._muted)

    def signal(self, frm, kind, data):
        """A handshake message from the person at server seat ``frm``."""
        if self._closed or self._media is None or frm < 0 or frm >= SEATS or frm == self._me:
            return
        if kind == "hello":
            if self._me < frm:
                pc = self._connect(frm)

                def offered(offer):
                    pc.setLocalDescription(offer).ready(
                        lambda done: self._out(frm, "offer", offer.getSdp())).except_(_failed)
                pc.createOffer().ready(offered).except_(_failed)
            elif self._peers[frm] is None:
                self._out(frm, "hello", "")
        elif kind == "offer" and frm < self._me:
            pc = self._connect(frm)

            def answered(answer):
                pc.setLocalDescription(answer).ready(
                    lambda done: self._out(frm, "answer", answer.getSdp())).except_(_failed)

            def set_(ignored):
                self._remoteSetDone(frm)
                pc.createAnswer().ready(answered).except_(_failed)
            pc.setRemoteDescription(SessionDescription(SessionDescription.OFFER, data)).ready(set_).except_(_failed)
        elif kind == "answer" and self._peers[frm] is not None:
            self._peers[frm].setRemoteDescription(SessionDescription(SessionDescription.ANSWER, data)).ready(
                lambda ignored: self._remoteSetDone(frm)).except_(_failed)
        elif kind == "ice" and self._peers[frm] is not None:
            c = _candidate(data)
            if c is not None:
                if self._remoteSet[frm]:
                    self._peers[frm].addIceCandidate(c)
                else:
                    self._early[frm].append(c)
        elif kind == "bye":
            self._drop(frm)

    def _connect(self, seat):
        self._drop(seat)
        pc = WebRtc.createPeerConnection(PeerConnectionConfig(), _Peer(self, seat))
        if self._media.getAudio() is not None:
            pc.addTrack(self._media.getAudio())
        self._peers[seat] = pc
        return pc

    def _remoteSetDone(self, seat):
        self._remoteSet[seat] = True
        for c in self._early[seat]:
            self._peers[seat].addIceCandidate(c)
        self._early[seat] = []

    def _drop(self, seat):
        if self._peers[seat] is not None:
            self._peers[seat].close()
            self._peers[seat] = None
        self._remoteSet[seat] = False
        self._early[seat] = []

    def close(self):
        """Hangs up on everyone and closes the microphone."""
        if self._closed:
            return
        self._closed = True
        for s in range(SEATS):
            if self._peers[s] is not None:
                self._out(s, "bye", "")
            self._drop(s)
        if self._media is not None:
            self._media.release()
            self._media = None
