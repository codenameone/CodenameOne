"""Push notifications: what reaches a phone in a pocket. The push says only
that there is something to fetch; which conversation, and from whom, is in the
envelopes, which only this device can read.

Only on a phone (Android and iOS) and only with ``appconfig.PUSH_APP_KEY`` set.
The simulator has no push service to register with, and a browser build is told
everything over the live channel while its page is open."""
from java.com.codename1.appkit import Net
from java.com.codename1.push import PushClient, PushListener
from java.com.codename1.ui import CN
from java.com.codenameone.examples.parley.api import PushDeviceDto

from parley import appconfig
from parley.chat import calls, messenger
from parley.live import livechannel
from parley.net import api, session

_state = {"client": None, "subscription": None}


def start():
    """Asks the platform for a push token. Called every time the app comes to
    the foreground; registering is idempotent."""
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


def signingOut(after):
    """Someone is signing out: the server forgets this phone for them, and
    ``after`` runs whether or not it could be reached."""
    # The PushKit token iOS rings calls through is a row of its own.
    calls.signingOut(lambda: _unregister(after))


def _unregister(then):
    device = _device()
    if device is None or session.user() is None:
        then()
        return
    # A failure is not kept for retrying. The row it would remove names
    # this phone's token, and the next sign-in on the phone takes that row
    # over for whoever signs in, as the server keeps a phone on the
    # account that signed in on it last.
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
    def onRegistration(self, registered):
        _state["subscription"] = registered
        signedIn()

    def onMessage(self, message):
        from parley.ui import nav
        # The push says nothing but "sync": which conversation, and from whom,
        # is in the envelopes. So a push fetches them, and opening it lands
        # on the chats.
        kind = message.getData().get("type")
        if kind == "sync" and session.user() is not None:
            messenger.sync()
            nav.home()
        elif kind == "call" and session.user() is not None:
            # Android rings a phone with no socket this way. The ring itself
            # comes over the socket: the server replays every call still
            # ringing to a device the moment it connects, so connect now
            # rather than wait out the retry backoff.
            livechannel.reconnect()

    def onError(self, error):
        # Nothing to tell the user: the app works without notifications, and
        # asks again the next time it comes to the foreground.
        from java.com.codename1.io import Log
        Log.p("Push registration failed: " + str(error.getCode()) + " " + str(error.getMessage()))
