"""Push notifications: a practice reminder or a class starting, for a phone in
a pocket.

The phone registers with the platform's push service once, and the token it
gets is handed to the Lingo server for whoever is signed in. Signing out takes
it back, so the next person to use the phone is not told about the last one's
classes. The server decides what to send and when; see the server's
``Notices``.

Only on a phone (Android and iOS) and only with ``appconfig.PUSH_APP_KEY``
set. The simulator has no push service to register with, and a browser build
is told everything over the live channel while its page is open."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log
from java.com.codename1.push import PushClient, PushListener
from java.com.codename1.ui import CN
from java.com.codenameone.examples.lingo.api import PushDeviceDto

from lingo import appconfig
from lingo.net import api, session

_client = None
_subscription = None


def start():
    """Asks the platform for a push token. Called every time the app comes to
    the foreground; registering is idempotent."""
    global _client
    if not available():
        return
    if _client is None:
        _client = PushClient.builder(appconfig.PUSH_APP_KEY).listener(_Listener()).build()
    _client.register()


def signedIn():
    """Someone has signed in: the server learns where to reach them."""
    device = _device()
    if device is not None and session.user() is not None:
        api.account().registerPush(device, Net.to(lambda saved: None, lambda status, message: None))


def signingOut(then):
    """Someone is signing out: the server forgets this phone for them, and
    then ``then`` runs, whether or not the server could be reached."""
    device = _device()
    if device is None or session.user() is None:
        then()
        return
    # A failure is not kept for retrying: the next sign-in on the phone takes
    # its row over for whoever signs in.
    api.account().unregisterPush(device, Net.to(lambda gone: then(), lambda status, message: then()))


def available():
    """Whether this build can be sent notifications at all."""
    if not appconfig.PUSH_APP_KEY or CN.isSimulator():
        return False
    platform = CN.getPlatformName()
    return platform == "and" or platform == "ios"


def _device():
    if _subscription is None:
        return None
    return PushDeviceDto(_subscription.getTransportId(), _subscription.getToken(), CN.getPlatformName())


class _Listener(PushListener):
    """Called on the event thread."""

    def onRegistration(self, registered):
        global _subscription
        _subscription = registered
        signedIn()

    def onMessage(self, message):
        # A reminder to practise, or a live session about to start: either
        # way the learner's home is where to go. The message's own words are
        # for the notification shade, not for the app.
        if session.user() is not None:
            from lingo.ui import nav
            nav.showLearn()

    def onError(self, error):
        # Nothing to tell the user: the app works without notifications, and
        # asks again the next time it comes to the foreground.
        Log.p("Push registration failed: " + str(error.getCode()) + " " + str(error.getMessage()))
