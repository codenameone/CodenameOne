"""Push notifications, the game's way of bringing a player back: a friend
accepted your challenge, your daily rewards are ready, and -- for admins
-- a player was flagged.

The device registers with ``com.codename1.push``, then hands its token to
the server, which sends through the Codename One push service. A player
can turn them off in Settings; the server is told, and stops.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log, Preferences
from java.com.codename1.push import PushClient, PushListener
from java.com.codename1.ui import CN
from java.com.codenameone.examples.tells.api import PushDeviceDto

from tells import appconfig
from tells.net import api, session

ENABLED = "tells.push"
_client = None
_subscription = None


def enabled():
    return Preferences.get(ENABLED, True)


def setEnabled(on):
    Preferences.set(ENABLED, on)
    if on:
        start()
    else:
        signingOut(lambda: None)


def start():
    global _client
    if not available() or not enabled():
        return
    if _client is None:
        _client = PushClient.builder(appconfig.PUSH_APP_KEY).listener(_Listener()).build()
    _client.register()


def signedIn():
    """Tells the server where to reach this device; called after signing in."""
    device = _device()
    if device is not None and session.user() is not None and enabled():
        api.account().registerPush(device, Net.to(lambda saved: None, lambda s, m: None))


def signingOut(then):
    device = _device()
    if device is None or session.user() is None:
        then()
        return
    api.account().unregisterPush(device, Net.to(lambda gone: then(), lambda s, m: then()))


def available():
    """Only on a phone with a push key configured; the simulator and the web
    build simply never ask."""
    if len(appconfig.PUSH_APP_KEY) == 0 or CN.isSimulator():
        return False
    platform = CN.getPlatformName()
    return "and" == platform or "ios" == platform


def _device():
    if _subscription is None:
        return None
    return PushDeviceDto(_subscription.getTransportId(), _subscription.getToken(), CN.getPlatformName())


class _Listener(PushListener):
    def onRegistration(self, registered):
        global _subscription
        _subscription = registered
        signedIn()

    def onMessage(self, message):
        """A tap on a notification opens the screen it is about."""
        if session.user() is None:
            return
        from tells.ui import nav
        # The keys are the ones the server's Broadcasts puts in `data`.
        screen = message.getData().get("screen")
        if "admin" == screen and session.user().admin():
            nav.adminConsole()
        elif "daily" == screen:
            nav.daily()
        elif "table" == screen and isinstance(message.getData().get("code"), str):
            # A friend saved you a seat: straight to their table.
            nav.joinTable(message.getData().get("code"))
        else:
            nav.home()

    def onError(self, error):
        Log.p("Push registration failed: " + str(error.getCode()) + " " + str(error.getMessage()))
