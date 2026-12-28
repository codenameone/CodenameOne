"""Push notifications: the change to a technician's day that reaches a phone
in a pocket.

The phone registers with the platform's push service once, and the token it
gets is handed to the Fieldline server for whoever is signed in. Signing out
takes it back, so the next person to use the phone is not told about the last
one's jobs. The server decides what to send and when; see the server's
``Notices``.

Only on a phone (Android and iOS) and only with appconfig.PUSH_APP_KEY set.
The simulator has no push service to register with, and a browser build is
told everything over the live channel while its page is open.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log
from java.com.codename1.push import PushClient, PushListener
from java.com.codename1.ui import CN
from java.com.codenameone.examples.fieldline.api import PushDeviceDto

from fieldline import appconfig
from fieldline.net import api, session

_client = None
# How long signing out waits for the server to forget this phone.
_PATIENCE = 5000
_subscription = None


def start():
    """Asks the platform for a push token. Called every time the app comes to
    the foreground; registering is idempotent, and the platform answers with
    the token it already gave when nothing has changed."""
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
    """Someone is signing out: the server forgets this phone for them, and then
    ``then`` runs. It runs whether or not the server could be reached, and after
    ``_PATIENCE`` when it has not said: signing out never waits long on a
    notification."""
    device = _device()
    if device is None or session.user() is None:
        then()
        return
    # A failure is not kept for retrying. The row it would remove names this
    # phone's token, and the next sign-in on the phone takes that row over for
    # whoever signs in, as the server keeps a phone on the account that signed
    # in on it last.
    over = []

    def once():
        if not over:
            over.append(True)
            then()

    def answered():
        # One that was not waited for can reach the server after the same
        # account signed in again, and takes its new row away: it is put back.
        if over:
            signedIn()
        once()

    CN.setTimeout(_PATIENCE, once)
    api.account().unregisterPush(device, Net.to(lambda gone: answered(), lambda status, message: answered()))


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
    """Called on the event thread. A message is about the plan: the app opens
    the day it changed, which reads the jobs from the server. The message's
    own words are for the notification shade, not for the app."""

    def onRegistration(self, registered):
        global _subscription
        _subscription = registered
        signedIn()

    def onMessage(self, message):
        # A change to the plan: the day that changed, which the home screen
        # reloads. It hears the same over the live channel when it is open.
        run = message.getData().get("run")
        if run is not None and session.user() is not None:
            from fieldline.ui import nav
            nav.showToday()

    def onError(self, error):
        # Nothing to tell the user: the app works without notifications, and
        # asks again the next time it comes to the foreground.
        Log.p("Push registration failed: " + str(error.getCode()) + " " + str(error.getMessage()))
