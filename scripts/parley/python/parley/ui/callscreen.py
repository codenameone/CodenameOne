"""The call in progress: who is on the other end, their video and yours, and
the buttons that end or mute it."""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout
from java.com.codename1.webrtc import VideoView

from parley.chat import calls
from parley.ui import lang, nav, ui


class _State:
    form = None
    previous = None
    showing = None
    remote = None
    remoteTrack = None
    local = None
    localTrack = None


_s = _State()


def show(call):
    if _s.form is None or _s.showing is not call:
        current = CN.getCurrentForm()
        if current is not _s.form or _s.previous is None:
            _s.previous = current
        _s.showing = call
        form = Form(BorderLayout())
        _s.form = form
        form.setName("Call")
        form.setUIID("PlCall")
        form.getContentPane().setUIID("PlCall")
        # Nothing under the notch or the home indicator.
        form.getContentPane().setSafeArea(True)
        form.getToolbar().hideToolbar()

        def back(e):
            if _s.showing is not None and calls.current() is _s.showing:
                if _s.showing.getState() == calls.RINGING:
                    calls.decline()
                # Otherwise the call goes on behind the app.
                _goBack()

        form.setBackCommand(lang.tr("Back"), None, back)
        _build(call)
        form.show()
    else:
        _build(call)


def refresh(call):
    if _s.form is not None and _s.showing is call:
        _build(call)


def closed(call):
    if _s.showing is not call:
        return
    _releaseViews()
    _s.showing = None
    was = _s.form
    _s.form = None
    if was is not None and CN.getCurrentForm() is not None and CN.getCurrentForm().equals(was):
        _goBack()


def _goBack():
    to = _s.previous
    _s.previous = None
    if to is not None:
        to.showBack()
    else:
        nav.home()


def _callAvatar(name):
    avatar = ui.avatar(name)
    avatar.setUIID("PlCallAvatar")
    return avatar


def _named(label, name):
    label.setName(name)
    return label


def _build(call):
    form = _s.form
    form.removeAll()
    stage = Container(LayeredLayout())
    stage.setName("callStage")
    remoteVideo = call.getRemoteVideo()
    if remoteVideo is not _s.remoteTrack:
        if _s.remote is not None:
            _s.remote.release()
        _s.remote = None if remoteVideo is None else VideoView(remoteVideo, False)
        _s.remoteTrack = remoteVideo
    localVideo = None if call.isCameraOff() else call.getLocalVideo()
    if localVideo is not _s.localTrack:
        if _s.local is not None:
            _s.local.release()
        _s.local = None if localVideo is None else VideoView(localVideo, True)
        _s.localTrack = localVideo
    who = BoxLayout.encloseY(FlowLayout.encloseCenter(_callAvatar(call.getPeerName())),
                             _named(Label(call.getPeerName(), "PlCallName"), "callName"),
                             _named(Label(lang.tr(_stateText(call)), "PlCallState"), "callState"))
    if _s.remote is not None:
        _s.remote.setName("remoteVideo")
        stage.add(_s.remote)
        top = Container(BorderLayout())
        top.add(BorderLayout.NORTH, who)
        stage.add(top)
    else:
        stage.add(BorderLayout.centerAbsolute(who))
    if _s.local is not None:
        _s.local.setName("localVideo")
        _s.local.setUIID("PlLocalVideo")
        _s.local.setPreferredW(CN.convertToPixels(28))
        _s.local.setPreferredH(CN.convertToPixels(38))
        corner = Container(BorderLayout())
        corner.add(BorderLayout.EAST, BoxLayout.encloseY(_s.local))
        stage.add(corner)
    form.add(BorderLayout.CENTER, stage)
    form.add(BorderLayout.SOUTH, _buttons(call))
    form.revalidate()


def _buttons(call):
    bar = Container(FlowLayout(Component.CENTER))
    bar.setName("callButtons")
    if not call.isOutgoing() and call.getState() == calls.RINGING:
        bar.add(_button(FontImage.MATERIAL_CALL_END, "decline", "PlCallHangUp", calls.decline))
        bar.add(_button(FontImage.MATERIAL_VIDEOCAM if call.isVideo() else FontImage.MATERIAL_CALL,
                        "answer", "PlCallAnswer", calls.answer))
        return bar
    bar.add(_button(FontImage.MATERIAL_MIC_OFF if call.isMuted() else FontImage.MATERIAL_MIC, "mute",
                    "PlCallButtonOn" if call.isMuted() else "PlCallButton", calls.toggleMute))
    bar.add(_button(FontImage.MATERIAL_VOLUME_UP, "speaker",
                    "PlCallButtonOn" if call.isSpeaker() else "PlCallButton", calls.toggleSpeaker))
    if call.isVideo():
        bar.add(_button(FontImage.MATERIAL_VIDEOCAM_OFF if call.isCameraOff() else FontImage.MATERIAL_VIDEOCAM,
                        "camera", "PlCallButtonOn" if call.isCameraOff() else "PlCallButton",
                        calls.toggleCamera))
        bar.add(_button(FontImage.MATERIAL_FLIP_CAMERA_IOS, "flipCamera", "PlCallButton", calls.flipCamera))
    bar.add(_button(FontImage.MATERIAL_CALL_END, "hangUp", "PlCallHangUp", calls.hangUp))
    return bar


def _button(icon, name, uiid, run):
    button = Button("", uiid)
    button.setName(name)
    FontImage.setMaterialIcon(button, icon, 5.5)
    button.addActionListener(lambda e: run())
    return button


def _stateText(call):
    state = call.getState()
    if state == calls.RINGING:
        return "Incoming video call" if call.isVideo() else "Incoming call"
    if state == calls.CALLING:
        return "Calling..."
    if state == calls.CONNECTING:
        return "Connecting..."
    if state == calls.CONNECTED:
        return "End-to-end encrypted"
    return "Call ended"


def _releaseViews():
    if _s.remote is not None:
        _s.remote.release()
    if _s.local is not None:
        _s.local.release()
    _s.remote = None
    _s.local = None
    _s.remoteTrack = None
    _s.localTrack = None
