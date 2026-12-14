"""Voice chat in a party: one WebRTC connection per other member, signalled
through the game link. The member whose name sorts first makes the offer,
so two members never offer to each other at once."""
from java.com.codename1.io import Log
from java.com.codename1.webrtc import (IceCandidate, IceServer, PeerConnection, PeerConnectionConfig,
                                        SessionDescription, WebRtc)
from java.com.codenameone.examples.dash.api import GameProtocol
from java.com.codenameone.examples.dash.rules import Json

_current = None


def available():
    return WebRtc.isSupported()


def start(link, username):
    global _current
    stop()
    v = Voice(link, username)
    _current = v

    def ready(m):
        if v.closed:
            m.release()
            return
        v.media = m
        v._connect()
        early = v.early
        v.early = []
        for frm, data in early:
            v.signal(frm, data)

    WebRtc.openUserMedia(True, False, False).ready(ready).except_(lambda err: Log.p("Voice unavailable: " + str(err)))
    return v


def current():
    return _current


def stop():
    global _current
    if _current is not None:
        _current.close()
        _current = None


class Voice(PeerConnection.Listener):
    def __init__(self, link, me):
        super().__init__()
        self._link = link
        self._me = me
        self._peers = {}
        self._owners = {}
        self.early = []
        self._members = []
        self.media = None
        self._muted = False
        self.closed = False
        self._listener = None

    def setListener(self, listener):
        """``listener`` has peers(connected) and muted(username, on)."""
        self._listener = listener

    def members(self, usernames):
        self._members = [] if usernames is None else list(usernames)
        if self.media is not None:
            self._connect()

    def _connect(self):
        keep = []
        for u in self._members:
            if not u or u == self._me:
                continue
            keep.append(u)
            if u not in self._peers and self._me < u:
                self._offer(u)
        for u in list(self._peers):
            if u not in keep:
                pc = self._peers.pop(u)
                self._owners.pop(id(pc), None)
                pc.close()
        self._notifyPeers()

    def _peer(self, u):
        pc = self._peers.get(u)
        if pc is None:
            cfg = PeerConnectionConfig().addIceServer(IceServer.stun("stun:stun.l.google.com:19302"))
            pc = WebRtc.createPeerConnection(cfg, self)
            audio = self.media.getAudio()
            if audio is not None:
                audio.setEnabled(not self._muted)
                pc.addTrack(audio)
            self._peers[u] = pc
            self._owners[id(pc)] = u
        return pc

    def _offer(self, u):
        pc = self._peer(u)

        def offered(o):
            pc.setLocalDescription(o).ready(lambda ok: self._send(u, "o\n" + o.getSdp()))

        pc.createOffer().ready(offered)

    def signal(self, frm, data):
        if self.closed or frm is None or data is None or len(data) < 2:
            return
        if self.media is None:
            self.early.append((frm, data))
            return
        kind = data[0]
        body = data[2:]
        if kind == "o":
            pc = self._peer(frm)

            def answered(a):
                pc.setLocalDescription(a).ready(lambda done: self._send(frm, "a\n" + a.getSdp()))

            pc.setRemoteDescription(SessionDescription(SessionDescription.OFFER, body)).ready(
                lambda ok: pc.createAnswer().ready(answered))
        elif kind == "a":
            pc = self._peers.get(frm)
            if pc is not None:
                pc.setRemoteDescription(SessionDescription(SessionDescription.ANSWER, body))
        elif kind == "c":
            pc = self._peers.get(frm)
            a = body.find("\n")
            b = -1 if a < 0 else body.find("\n", a + 1)
            if pc is not None and b > a:
                pc.addIceCandidate(IceCandidate(body[:a], int(body[a + 1:b]), body[b + 1:]))

    def mutedBy(self, username, on):
        if self._listener is not None:
            self._listener.muted(username, on)

    def setMuted(self, m):
        self._muted = m
        if self.media is not None and self.media.getAudio() is not None:
            self.media.getAudio().setEnabled(not m)
        self._link.send('{"type":"' + GameProtocol.MUTE + '","on":' + ("true" if m else "false") + '}')

    def isMuted(self):
        return self._muted

    def _send(self, to, data):
        if not self.closed:
            self._link.send('{"type":"' + GameProtocol.VOICE + '","to":' + Json.write(to) + ',"data":'
                            + Json.write(data) + '}')

    def close(self):
        self.closed = True
        for pc in self._peers.values():
            pc.close()
        self._peers.clear()
        self._owners.clear()
        if self.media is not None:
            self.media.release()
            self.media = None

    def iceCandidate(self, connection, c):
        u = self._owners.get(id(connection))
        if u is not None:
            self._send(u, "c\n" + str(c.getSdpMid()) + "\n" + str(c.getSdpMLineIndex()) + "\n" + c.getCandidate())

    def stateChanged(self, connection, state):
        self._notifyPeers()

    def remoteTrack(self, connection, track):
        WebRtc.setSpeakerphone(True)

    def _notifyPeers(self):
        if self._listener is None:
            return
        self._listener.peers([u for u, pc in self._peers.items() if pc.getState() == PeerConnection.CONNECTED])
