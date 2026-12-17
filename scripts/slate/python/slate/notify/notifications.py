"""Push notifications: the booking news that reaches a phone in a pocket.

The phone registers with the platform's push service once, and the token it
gets is handed to the Slate server for whoever is signed in. Signing out takes
it back, so the next person to use the phone is not told about the last one's
appointments. The server decides what to send and when.

Only on a phone (Android and iOS) and only with ``appconfig.PUSH_APP_KEY`` set.
The simulator has no push service to register with, and a browser build is told
everything over the live channel while its page is open."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log
from java.com.codename1.push import PushClient, PushListener
from java.com.codename1.ui import CN
from java.com.codenameone.examples.slate.api import PushDeviceDto

from slate import appconfig
from slate.net import api, session

_state = {"client": None, "subscription": None}


def _quiet(status, message):
    pass


def start():
    """Asks the platform for a push token. Called every time the app comes to
    the foreground; registering is idempotent, and the platform answers with
    the token it already gave when nothing has changed."""
    if not available():
        return
    if _state["client"] is None:
        _state["client"] = PushClient.builder(appconfig.PUSH_APP_KEY).listener(_Listener()).build()
    _state["client"].register()


def signedIn():
    """Someone has signed in: the server learns where to reach them."""
    device = _device()
    if device is not None and session.user() is not None:
        owner = session.owner()

        def reconcile(*ignored):
            # Answered for an account that has since signed out, and perhaps
            # after the next one's registration: sent again now, this one
            # lands last and the phone is the current account's. A failure
            # may be a lost answer to a registration that did commit, so it
            # is reconciled the same way.
            if session.user() is not None and owner != session.owner():
                signedIn()

        api.account().registerPush(device, Net.to(reconcile, reconcile))


def signingOut(then):
    """Someone is signing out: the server forgets this phone for them, and then
    ``then`` runs. It runs whether or not the server could be reached; signing
    out never waits on a notification."""
    device = _device()
    if device is None or session.user() is None:
        then()
        return
    # A failure is not kept for retrying. The row it would remove names this
    # phone's token, and the next sign-in on the phone takes that row over for
    # whoever signs in, as the server keeps a phone on the account that signed
    # in on it last.
    api.account().unregisterPush(device, Net.to(lambda gone: then(), lambda status, message: then()))


def available():
    """Whether this build can be sent notifications at all."""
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
    """Called on the event thread. A message is about an appointment -- a
    reminder, a waitlist place offered, a booking the business moved: the app
    opens the appointments, which it reads from the server. The message's own
    words are for the notification shade, not for the app."""

    def onRegistration(self, registered):
        _state["subscription"] = registered
        signedIn()

    def onMessage(self, message):
        from slate.ui import nav
        kind = message.getData().get("kind")
        # A message with no title is a silent one, which the push client has
        # already applied.
        title = message.getTitle()
        if kind is not None and title and session.user() is not None:
            nav.showAppointments()

    def onError(self, error):
        # Nothing to tell the user: the app works without notifications, and
        # asks again the next time it comes to the foreground.
        Log.p("Push registration failed: " + str(error.getCode()) + " " + str(error.getMessage()))
