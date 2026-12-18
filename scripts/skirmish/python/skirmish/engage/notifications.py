"""Push: the device registers with Codename One's push service, and tells the
server its token so a friend's challenge or a campaign can reach it. A tapped
notification opens the screen it names."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log, Preferences
from java.com.codename1.push import PushClient, PushListener
from java.com.codename1.ui import CN
from java.com.codenameone.examples.skirmish.api import PushDeviceDto

from skirmish import appconfig
from skirmish.engage import telemetry
from skirmish.net import api, session

_ENABLED = "skirmish.push"
_state = {"client": None, "subscription": None}


def enabled():
    return Preferences.get(_ENABLED, True)


def setEnabled(on):
    Preferences.set(_ENABLED, on)
    if on:
        start()
    else:
        signingOut(lambda: None)


def start():
    if not available() or not enabled():
        return
    if _state["client"] is None:
        _state["client"] = PushClient.builder(appconfig.PUSH_APP_KEY).listener(_Listener()).build()
    _state["client"].register()


def signedIn():
    device = _device()
    if device is not None and session.user() is not None and enabled():
        api.account().registerPush(device, Net.to(lambda saved: None, lambda s, m: None))


def signingOut(then):
    """Forgets this device at the server before the session ends, so the next
    account on the phone does not get the last one's notifications."""
    device = _device()
    if device is None or session.user() is None:
        then()
        return
    api.account().unregisterPush(device, Net.to(lambda gone: then(), lambda s, m: then()))


def available():
    if not appconfig.PUSH_APP_KEY or CN.isSimulator():
        return False
    platform = CN.getPlatformName()
    return platform == "and" or platform == "ios"


def _device():
    sub = _state["subscription"]
    if sub is None:
        return None
    return PushDeviceDto(sub.getTransportId(), sub.getToken(), CN.getPlatformName())


class _Listener(PushListener):
    def onRegistration(self, registered):
        _state["subscription"] = registered
        signedIn()

    def onMessage(self, message):
        from skirmish.ui import nav
        if session.user() is None:
            return
        data = message.getData()
        challenge = data.get("challenge")
        screen = data.get("screen")
        campaign = data.get("campaign")
        if campaign is not None:
            telemetry.pushOpened(str(campaign))
        if challenge is not None:
            nav.challenge(str(challenge))
        elif screen == "admin" and session.user().admin():
            nav.adminConsole()
        else:
            nav.screen("" if screen is None else str(screen))

    def onError(self, error):
        Log.p("Push registration failed: " + str(error.getCode()) + " " + str(error.getMessage()))
