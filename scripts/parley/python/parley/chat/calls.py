"""Voice and video calls: WebRTC between two devices, with the server relaying
only the signalling (offer, answer, ICE candidates) and the ring. The media
goes peer to peer and is encrypted by DTLS-SRTP.

One call at a time. ``current()`` is the call on screen; the call screen
renders what this module says and sends back toggles."""
import time

from java.com.codename1.appkit import Net
from java.com.codename1.call import CallEndReason, CallHandle
from java.com.codename1.call.session import CallActionAdapter, CallConfiguration
from java.com.codename1.call.session import Calls as SystemCalls
from java.com.codename1.call.voip import VoipPush, VoipPushListener
from java.com.codename1.io import Log
from java.com.codename1.ui import CN
from java.com.codename1.webrtc import (IceCandidate, IceServer, PeerConnection, PeerConnectionConfig,
                                       SessionDescription, WebRtc)
from java.com.codenameone.examples.parley.api import CallSignalDto, CallStartDto, PushDeviceDto

from parley import telemetry
from parley.crypto import identity
from parley.net import api, session
from parley.store import store

OFFER = "OFFER"
ANSWER = "ANSWER"
ICE = "ICE"
ACCEPT = "ACCEPT"
DECLINE = "DECLINE"
END = "END"

RINGING = "ringing"
CALLING = "calling"
CONNECTING = "connecting"
CONNECTED = "connected"
ENDED = "ended"


class _State:
    current = None
    systemReady = False
    voipToken = None


_s = _State()


def _now():
    return int(time.time() * 1000)


class Call:
    """One call, as the call screen reads it."""

    def __init__(self, callId, uuid, conversationId, peerName, video, outgoing):
        self.id = callId
        self.uuid = uuid
        self.conversationId = conversationId
        self.peerName = peerName
        self.video = video
        self.outgoing = outgoing
        self.state = CALLING if outgoing else RINGING
        self.media = None
        self.connection = None
        self.offer = None
        self.early = []
        self.remoteSet = False
        self.offerTaken = False
        self.system = None
        self.muted = False
        self.speaker = False
        self.cameraOff = False
        self.remoteVideo = None
        self.answeredAt = 0

    def getPeerName(self):
        return self.peerName

    def isVideo(self):
        return self.video

    def isOutgoing(self):
        return self.outgoing

    def getState(self):
        return self.state

    def isMuted(self):
        return self.muted

    def isSpeaker(self):
        return self.speaker

    def isCameraOff(self):
        return self.cameraOff

    def getLocalVideo(self):
        return None if self.media is None else self.media.getVideo()

    def getRemoteVideo(self):
        return self.remoteVideo


def current():
    return _s.current


def supported():
    return WebRtc.isSupported()


# ------------------------------------------------------------------ setting up

class _SystemActions(CallActionAdapter):
    def answerRequested(self, callId, action):
        call = _byUuid(callId)
        if call is not None and not call.outgoing and call.state == RINGING:
            answer()

    def endRequested(self, callId, action):
        call = _byUuid(callId)
        if call is not None:
            call.system = None
            if call.state == RINGING and not call.outgoing:
                decline()
            else:
                hangUp()

    def muteRequested(self, callId, muted, action):
        call = _byUuid(callId)
        if call is not None and call.muted != muted:
            toggleMute()

    def providerReset(self):
        if _s.current is not None:
            _s.current.system = None
            hangUp()


class _VoipEvents(VoipPushListener):
    def callReceived(self, pushed):
        _pushedCall(pushed)

    def tokenChanged(self, token):
        _registerVoip(token)


def signedIn():
    """Someone signed in: let the system know calls can be reported, and ask
    iOS to ring through PushKit."""
    if not _s.systemReady and SystemCalls.isSupported():
        _s.systemReady = True
        SystemCalls.configure(CallConfiguration().displayName("Parley").videoSupported(True)
                              .includesCallsInRecents(True))
        SystemCalls.addActionListener(_SystemActions())
    if VoipPush.isSupported():
        VoipPush.setListener(_VoipEvents())
        VoipPush.register().ready(_registerVoip)


def signingOut(then):
    """Takes the PushKit token off the server before the account goes."""
    token = _s.voipToken
    _s.voipToken = None
    if token is None or session.user() is None:
        then()
        return
    api.account().unregisterPush(PushDeviceDto("apns", token, "ios-voip"),
                                 Net.to(lambda gone: then(), lambda status, message: then()))


def _registerVoip(token):
    if token is not None and len(token) > 0 and session.user() is not None:
        _s.voipToken = token
        api.account().registerPush(PushDeviceDto("apns", token, "ios-voip"),
                                   Net.to(lambda saved: None, lambda status, message: Log.p("VoIP push: " + str(message))))


def _pushedCall(pushed):
    system = pushed.getSession()
    if pushed.isStale() or system is None:
        return
    if _s.current is not None:
        if _s.current.uuid == system.getCallId():
            _s.current.system = system
        return
    callId = "" if pushed.getData() is None else pushed.getData()
    call = Call(callId, system.getCallId(), "", system.getDisplayName(), False, False)
    call.system = system
    _s.current = call
    from parley.chat import messenger
    messenger.sync()


def _byUuid(uuid):
    c = _s.current
    return c if c is not None and c.uuid.lower() == uuid.lower() else None


# ------------------------------------------------------------- placing a call

def start(conversationId, video):
    from parley.ui import callscreen, lang, ui
    if _s.current is not None:
        callscreen.show(_s.current)
        return
    if not supported():
        ui.say(lang.tr("Calls are not available on this device"))
        return

    def started(row):
        if row.state() == "BUSY":
            ui.say(lang.tr("They are on another call"))
            return
        known = store.conversation(conversationId)
        name = row.callee() if known is None else known.title()
        call = Call(row.id(), row.uuid(), conversationId, name, video, True)
        _s.current = call
        telemetry.callStarted(video)
        _report(call)
        callscreen.show(call)

        def offered():
            call.connection.createOffer().ready(
                lambda offer: call.connection.setLocalDescription(offer).ready(
                    lambda done: _send(call, OFFER, offer.getSdp())).except_(lambda why: _failed(call, why))
            ).except_(lambda why: _failed(call, why))

        _connect(call, offered)

    api.calls().start(CallStartDto(conversationId, video), Net.to(started, ui.fail))


def _report(call):
    if not _s.systemReady or call.system is not None:
        return
    handle = CallHandle.generic(call.peerName)
    if call.outgoing:
        reported = SystemCalls.reportOutgoing(call.uuid, handle, call.peerName, call.video)
    else:
        reported = SystemCalls.reportIncoming(call.uuid, handle, call.peerName, call.video)

    def got(system):
        if _s.current is call:
            call.system = system
            if call.outgoing:
                system.reportStartedConnecting()
        else:
            system.end(CallEndReason.REMOTE_ENDED)

    reported.ready(got)


# ------------------------------------------------------------------ answering

def answer():
    call = _s.current
    if call is None or call.outgoing or call.state != RINGING:
        return
    _state(call, CONNECTING)
    _send(call, ACCEPT, "")

    def ready():
        if call.offer is not None:
            _answerOffer(call)

    _connect(call, ready)


def _answerOffer(call):
    offer = call.offer
    call.offer = None
    call.offerTaken = True

    def set_(done):
        _remoteSet(call)
        call.connection.createAnswer().ready(
            lambda reply: call.connection.setLocalDescription(reply).ready(
                lambda ok: _send(call, ANSWER, reply.getSdp())).except_(lambda why: _failed(call, why))
        ).except_(lambda why: _failed(call, why))

    call.connection.setRemoteDescription(offer).ready(set_).except_(lambda why: _failed(call, why))


def decline():
    call = _s.current
    if call is None:
        return
    _send(call, DECLINE, "")
    _finish(call, CallEndReason.LOCAL_ENDED)


def hangUp():
    call = _s.current
    if call is None:
        return
    _send(call, END, "")
    _finish(call, CallEndReason.LOCAL_ENDED)


# ------------------------------------------------------------- during the call

def toggleMute():
    from parley.ui import callscreen
    call = _s.current
    if call is None:
        return
    call.muted = not call.muted
    if call.media is not None and call.media.getAudio() is not None:
        call.media.getAudio().setEnabled(not call.muted)
    if call.system is not None:
        call.system.setMuted(call.muted)
    callscreen.refresh(call)


def toggleSpeaker():
    from parley.ui import callscreen
    call = _s.current
    if call is None:
        return
    call.speaker = not call.speaker
    WebRtc.setSpeakerphone(call.speaker)
    callscreen.refresh(call)


def toggleCamera():
    from parley.ui import callscreen
    call = _s.current
    if call is None or call.media is None or call.media.getVideo() is None:
        return
    call.cameraOff = not call.cameraOff
    call.media.getVideo().setEnabled(not call.cameraOff)
    callscreen.refresh(call)


def flipCamera():
    call = _s.current
    if call is not None and call.media is not None and call.media.getVideo() is not None:
        call.media.getVideo().switchCamera()


# ------------------------------------------------------------------- the media

def _connect(call, then):
    from parley.ui import callscreen, lang, ui

    def opened(media):
        if _s.current is not call:
            media.release()
            return
        call.media = media
        callscreen.refresh(call)
        api.calls().iceServers(Net.to(lambda ice: _open(call, ice, then),
                                      lambda status, message: _open(call, None, then)))

    def refused(failure):
        ui.say(lang.tr("Parley needs the microphone for calls"))
        hangUp()

    WebRtc.openUserMedia(True, call.video, True).ready(opened).except_(refused)


class _PeerEvents(PeerConnection.Listener):
    def __init__(self, call):
        self.call = call

    def iceCandidate(self, connection, candidate):
        call = self.call
        if _s.current is call:
            mid = candidate.getSdpMid()
            _send(call, ICE, ("" if mid is None else mid) + "\t" + str(candidate.getSdpMLineIndex())
                  + "\t" + candidate.getCandidate())

    def stateChanged(self, connection, state):
        from parley.ui import lang, ui
        call = self.call
        if _s.current is not call:
            return
        if state == PeerConnection.CONNECTED:
            if call.answeredAt == 0:
                call.answeredAt = _now()
            _state(call, CONNECTED)
            if call.system is not None:
                call.system.reportConnected()
        elif state == PeerConnection.FAILED:
            ui.say(lang.tr("The call was lost"))
            hangUp()

    def remoteTrack(self, connection, track):
        from parley.ui import callscreen
        call = self.call
        if _s.current is call and track.isVideo():
            call.remoteVideo = track
            callscreen.refresh(call)


def _open(call, ice, then):
    if _s.current is not call:
        return
    config = PeerConnectionConfig()
    if ice is not None and ice.servers() is not None:
        for server in ice.servers():
            config.addIceServer(IceServer(list(server.urls()), server.username(), server.credential()))
    call.connection = WebRtc.createPeerConnection(config, _PeerEvents(call))
    if call.media.getAudio() is not None:
        call.connection.addTrack(call.media.getAudio())
    if call.media.getVideo() is not None:
        call.connection.addTrack(call.media.getVideo())
    WebRtc.setSpeakerphone(call.video)
    call.speaker = call.video
    then()


def _remoteSet(call):
    call.remoteSet = True
    for each in call.early:
        call.connection.addIceCandidate(each)
    call.early.clear()


def _failed(call, why):
    from parley.ui import lang, ui
    Log.p("Call failed: " + str(why))
    if _s.current is not None and _s.current is call:
        ui.say(lang.tr("The call could not be connected"))
        hangUp()


# ------------------------------------------------------------------ signalling

def _send(call, kind, payload):
    if len(call.id) == 0:
        return
    api.calls().signal(call.id, CallSignalDto(call.id, kind, payload, identity.deviceId()),
                       Net.to(lambda row: None, lambda status, message: Log.p("Call signal " + kind + ": " + str(message))))


def _text(frame, key):
    value = frame.get(key)
    return value if isinstance(value, str) else ""


def _isVideo(frame):
    value = frame.get("video")
    return value is True or str(value).lower() == "true"


def frame(message):
    """A call frame from the live channel."""
    from parley.ui import lang, ui
    event = _text(message, "event")
    callId = _text(message, "id")
    if event == "ring":
        _ring(message, callId)
        return
    call = _s.current
    if call is None or call.id != callId:
        return
    if event == "answered":
        # Another of this account's devices answered: stop ringing here, or
        # stop connecting, if this one answered too and lost.
        by = _text(message, "answeredBy")
        if not call.outgoing and (call.state == RINGING or (len(by) > 0 and by != identity.deviceId())):
            _finish(call, CallEndReason.REMOTE_ENDED)
        return
    signal = _text(message, "signal")
    payload = _text(message, "payload")
    state = _text(message, "state")
    if signal == OFFER and not call.outgoing:
        if call.offerTaken:
            return
        call.offer = SessionDescription(SessionDescription.OFFER, payload)
        if call.connection is not None:
            _answerOffer(call)
    elif signal == ANSWER and call.outgoing and call.connection is not None:
        _state(call, CONNECTING)
        call.connection.setRemoteDescription(SessionDescription(SessionDescription.ANSWER, payload)).ready(
            lambda done: _remoteSet(call)).except_(lambda why: _failed(call, why))
    elif signal == ACCEPT and call.outgoing:
        _state(call, CONNECTING)
    elif signal == ICE:
        candidate = _candidate(payload)
        if candidate is None:
            return
        if call.connection is not None and call.remoteSet:
            call.connection.addIceCandidate(candidate)
        else:
            call.early.append(candidate)
    elif signal == DECLINE or signal == END or state in ("ENDED", "MISSED", "DECLINED"):
        if signal == DECLINE or state == "DECLINED":
            ui.say(lang.tr("They declined the call"))
        _finish(call, CallEndReason.REMOTE_ENDED)


def _ring(message, callId):
    from parley.ui import callscreen
    if _s.current is not None:
        # Only a call a VoIP push started is filled in: it knows its id but
        # not its conversation. A ring the server replays when the socket
        # reconnects names a call this phone already shows.
        cur = _s.current
        if len(cur.conversationId) == 0 and (len(cur.id) == 0 or cur.id == callId):
            pushed = Call(callId, _text(message, "uuid"), _text(message, "conversationId"),
                          _text(message, "callerName"), _isVideo(message), False)
            pushed.system = cur.system
            _s.current = pushed
            callscreen.show(pushed)
        return
    if not supported():
        return
    call = Call(callId, _text(message, "uuid"), _text(message, "conversationId"),
                _text(message, "callerName"), _isVideo(message), False)
    _s.current = call
    _report(call)
    callscreen.show(call)


def _candidate(payload):
    first = payload.find("\t")
    second = -1 if first < 0 else payload.find("\t", first + 1)
    if second < 0:
        return None
    try:
        index = int(payload[first + 1:second])
    except ValueError:
        return None
    mid = payload[0:first]
    return IceCandidate(None if len(mid) == 0 else mid, index, payload[second + 1:])


def _state(call, state):
    from parley.ui import callscreen
    call.state = state
    callscreen.refresh(call)


def _finish(call, reason):
    from parley.chat import messenger
    from parley.ui import callscreen
    if _s.current is not call:
        return
    _s.current = None
    call.state = ENDED
    if call.connection is not None:
        call.connection.close()
    if call.media is not None:
        call.media.release()
    if call.system is not None:
        if reason == CallEndReason.LOCAL_ENDED:
            call.system.end(reason)
        else:
            call.system.reportEndedRemotely(reason)
        call.system = None
    telemetry.callEnded(call.answeredAt > 0, 0 if call.answeredAt == 0 else (_now() - call.answeredAt) // 1000)
    callscreen.closed(call)
    CN.callSerially(messenger.sync)
