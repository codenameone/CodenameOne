"""A live class on video.

The host is the hub: every learner holds one peer connection, to the host,
and the host holds one to each learner. That is the shape of a small class --
everyone sees the teacher, the teacher sees everyone -- and it keeps a phone
from opening a connection per classmate. A class of more than a handful wants
an SFU instead; the signalling stays the same.

The signalling goes over the app's live channel, which the server relays only
between people seated in the session while it is live:

- a learner entering sends ``hello`` to the room;
- the host answers a ``hello`` with an ``offer`` to that learner alone;
- ``answer`` and ``ice`` go back and forth; ``bye`` closes one connection.

Early ICE candidates are kept until the remote description is set, since a
candidate cannot be added before it."""
from java.com.codename1.io import Log
from java.com.codename1.ui import Button, CN, Command, Component, Container, FontImage, Form, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.plaf import Style
from java.com.codename1.webrtc import (IceCandidate, PeerConnection, PeerConnectionConfig, SessionDescription,
                                       VideoView, WebRtc)

from lingo import telemetry
from lingo.live import livechannel
from lingo.net import session as account_session
from lingo.ui import lang, ui

_current = None


class _Peer:
    def __init__(self, username, name):
        self.username = username
        self.name = name
        self.connection = None
        self.video = None
        self.remoteSet = False
        self.early = []


def enter(live, previous):
    """Opens the room of live session ``live``, over ``previous``."""
    global _current
    if _current is not None:
        _current.leave(False)
    _current = LiveRoom(live, previous)
    telemetry.liveJoined(_current.host)
    _current.build()


class _Signals(livechannel.Adapter):
    def __init__(self, room):
        self._room = room

    def sessionChanged(self, id, state):
        if id == self._room.session.id() and state == "ended":
            ui.say(lang.tr("The class has ended"))
            self._room.leave(True)

    def signal(self, room, sender, senderName, fromHost, kind, data):
        if room == self._room.session.id():
            self._room.signalled(sender, senderName, fromHost, kind, data)


class _PeerEvents(PeerConnection.Listener):
    def __init__(self, room, peer):
        self._room = room
        self._peer = peer

    def iceCandidate(self, connection, c):
        livechannel.signal(self._room.session.id(), self._peer.username, "ice",
                           ("" if c.getSdpMid() is None else c.getSdpMid()) + "\t"
                           + str(c.getSdpMLineIndex()) + "\t" + c.getCandidate())

    def stateChanged(self, connection, state):
        if state == PeerConnection.FAILED:
            self._room.drop(self._peer.username)

    def remoteTrack(self, connection, track):
        if track.isVideo():
            self._peer.video = track
            self._room.render()


class LiveRoom:
    def __init__(self, live, previous):
        self.session = live
        self.previous = previous
        self.host = live.mine()
        self.peers = {}
        self.media = None
        self.form = None
        self.stage = None
        self.selfView = None
        self.muted = False
        self.cameraOff = False

    def build(self):
        f = Form("", BorderLayout())
        self.form = f
        f.setName("LiveRoom")
        f.setUIID("LnRoom")
        f.getContentPane().setUIID("LnRoom")
        f.getToolbar().hideToolbar()
        ui.watch(f)
        bar = Container(BorderLayout())
        bar.setUIID("LnRoomBar")
        bar.setSafeArea(True)
        words = Container(BoxLayout.y())
        words.add(BoxLayout.encloseX(Label(lang.tr("LIVE"), "LnLiveBadge")))
        words.add(Label(self.session.title(), "LnRoomTitle"))
        bar.add(BorderLayout.CENTER, words)
        f.add(BorderLayout.NORTH, bar)
        self.stage = Container(BorderLayout())
        self.stage.setUIID("LnRoom")
        self.stage.setName("stage")
        self.selfView = Container(BorderLayout())
        self.selfView.setUIID("LnSelfView")
        self.selfView.setPreferredSize(Dimension(CN.convertToPixels(24), CN.convertToPixels(32)))
        layers = Container(LayeredLayout())
        layers.add(self.stage)
        layers.add(FlowLayout.encloseRightBottom(self.selfView))
        f.add(BorderLayout.CENTER, layers)
        f.add(BorderLayout.SOUTH, self._controls())
        f.setBackCommand(Command.create("", None, lambda e: self.leave(True)))
        self._waiting(lang.tr("You're live. Learners appear here as they join.") if self.host
                      else lang.tr("Connecting to {0}...", self.session.hostName()))
        f.show()
        if not WebRtc.isSupported():
            self._waiting(lang.tr("Live video needs the phone app. The class is on: open Lingo on "
                                  "iOS or Android to take part."))
            return
        livechannel.listen(_Signals(self), self)

        def opened(media):
            if _current is not self:
                media.release()
                return
            self.media = media
            if media.getVideo() is not None:
                self.selfView.removeAll()
                self.selfView.add(BorderLayout.CENTER, VideoView(media.getVideo(), True))
                f.revalidate()
            if not self.host:
                livechannel.signal(self.session.id(), "", "hello", "")

        def refused(failure):
            ui.say(lang.tr("Lingo needs the camera and microphone for live classes"))
            self.leave(True)

        WebRtc.openUserMedia(True, True, True).ready(opened).except_(refused)

    def _controls(self):
        row = Container(FlowLayout(Component.CENTER))
        row.setUIID("LnRoomBar")
        row.setSafeArea(True)
        mute = Button("", "LnRoomButton")
        mute.setName("mute")
        FontImage.setMaterialIcon(mute, FontImage.MATERIAL_MIC, 5.0)

        def muting(e):
            self.muted = not self.muted
            if self.media is not None and self.media.getAudio() is not None:
                self.media.getAudio().setEnabled(not self.muted)
            FontImage.setMaterialIcon(mute, FontImage.MATERIAL_MIC_OFF if self.muted
                                      else FontImage.MATERIAL_MIC, 5.0)

        mute.addActionListener(muting)
        camera = Button("", "LnRoomButton")
        camera.setName("camera")
        FontImage.setMaterialIcon(camera, FontImage.MATERIAL_VIDEOCAM, 5.0)

        def cameraToggled(e):
            self.cameraOff = not self.cameraOff
            if self.media is not None and self.media.getVideo() is not None:
                self.media.getVideo().setEnabled(not self.cameraOff)
            FontImage.setMaterialIcon(camera, FontImage.MATERIAL_VIDEOCAM_OFF if self.cameraOff
                                      else FontImage.MATERIAL_VIDEOCAM, 5.0)

        camera.addActionListener(cameraToggled)
        flip = Button("", "LnRoomButton")
        flip.setName("flip")
        FontImage.setMaterialIcon(flip, FontImage.MATERIAL_CAMERASWITCH, 5.0)

        def flipped(e):
            if self.media is not None and self.media.getVideo() is not None:
                self.media.getVideo().switchCamera()

        flip.addActionListener(flipped)
        end = Button("", "LnRoomHangUp")
        end.setName("leave-room")
        FontImage.setMaterialIcon(end, FontImage.MATERIAL_CALL_END, 5.0)
        end.addActionListener(lambda e: self.leave(True))
        row.add(mute).add(camera).add(flip).add(end)
        return row

    def _waiting(self, text):
        self.stage.removeAll()
        # In the top part of the stage: the self view sits at its bottom.
        box = Container(BoxLayout.y())
        box.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        box.getAllStyles().setPaddingTop(28)
        box.add(BorderLayout.centerAbsolute(ui.avatar(account_session.user().displayName() if self.host
                                                      else self.session.hostName())))
        box.add(ui.text(text, "LnRoomText"))
        self.stage.add(BorderLayout.NORTH, box)
        self.form.revalidate()

    def signalled(self, sender, senderName, fromHost, kind, data):
        room = self.session.id()
        if kind == "hello" and self.host:
            peer = self._replace(sender, senderName)
            pc = peer.connection

            def offered(offer):
                pc.setLocalDescription(offer).ready(
                    lambda done: livechannel.signal(room, sender, "offer", offer.getSdp())).except_(self._failed)

            pc.createOffer().ready(offered).except_(self._failed)
        elif kind == "offer" and not self.host and fromHost:
            peer = self._replace(sender, senderName)
            pc = peer.connection

            def answered(answer):
                pc.setLocalDescription(answer).ready(
                    lambda done: livechannel.signal(room, sender, "answer", answer.getSdp())).except_(self._failed)

            def remote(done):
                self._remoteSet(peer)
                pc.createAnswer().ready(answered).except_(self._failed)

            pc.setRemoteDescription(SessionDescription(SessionDescription.OFFER, data)).ready(remote) \
                .except_(self._failed)
        elif kind == "answer":
            peer = self.peers.get(sender)
            if peer is not None:
                peer.connection.setRemoteDescription(SessionDescription(SessionDescription.ANSWER, data)) \
                    .ready(lambda done: self._remoteSet(peer)).except_(self._failed)
        elif kind == "ice":
            peer = self.peers.get(sender)
            candidate = _candidate(data)
            if peer is not None and candidate is not None:
                if peer.remoteSet:
                    peer.connection.addIceCandidate(candidate)
                else:
                    peer.early.append(candidate)
        elif kind == "bye":
            self.drop(sender)

    def _replace(self, username, name):
        """A fresh connection to ``username``, closing any older one: a
        learner who drops and comes back says hello again."""
        self.drop(username)
        peer = _Peer(username, name)
        peer.connection = WebRtc.createPeerConnection(PeerConnectionConfig(), _PeerEvents(self, peer))
        if self.media is not None:
            if self.media.getAudio() is not None:
                peer.connection.addTrack(self.media.getAudio())
            if self.media.getVideo() is not None:
                peer.connection.addTrack(self.media.getVideo())
        self.peers[username] = peer
        return peer

    def _remoteSet(self, peer):
        peer.remoteSet = True
        for each in peer.early:
            peer.connection.addIceCandidate(each)
        peer.early = []

    def drop(self, username):
        peer = self.peers.pop(username, None)
        if peer is not None:
            peer.connection.close()
            self.render()

    def render(self):
        """The learner sees the host; the host sees everyone, in a grid."""
        showing = [p for p in self.peers.values() if p.video is not None]
        if not showing:
            self._waiting(lang.tr("You're live. Learners appear here as they join.") if self.host
                          else lang.tr("Waiting for {0}'s video...", self.session.hostName()))
            return
        self.stage.removeAll()
        columns = 1 if len(showing) == 1 else 2
        grid = Container(GridLayout((len(showing) + columns - 1) // columns, columns))
        for p in showing:
            tile = Container(LayeredLayout())
            tile.add(VideoView(p.video, False))
            tile.add(FlowLayout.encloseBottom(Label(p.name, "LnEngine")))
            grid.add(tile)
        self.stage.add(BorderLayout.CENTER, grid)
        self.form.revalidate()

    def _failed(self, why):
        Log.e(why)
        ui.say(lang.tr("The video connection failed"))

    def leave(self, back):
        """Closes every connection; ``back`` returns to the screen the room
        was opened from."""
        global _current
        livechannel.unlisten(self)
        livechannel.signal(self.session.id(), "", "bye", "")
        for p in list(self.peers.values()):
            p.connection.close()
        self.peers.clear()
        if self.media is not None:
            self.media.release()
            self.media = None
        if _current is self:
            _current = None
        if back and self.previous is not None:
            self.previous.showBack()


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
    return IceCandidate(mid if mid else None, index, data[b + 1:])
