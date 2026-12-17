"""The few things about the app that are settings and not code."""
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.java.lang import System

# Where the server is when nothing says otherwise: a server started on this
# machine with `cn1:backend`. Change this to your deployment's address before
# you ship; until then the settings screen can point a build at another
# server, which is how a phone reaches a laptop on the same network.
DEFAULT_SERVER = "http://localhost:8080"
# The id the server knows this app by. The same constant is in the server's
# SecurityConfig.
CLIENT_ID = "papercut-app"
# The address the server hands the authorization code back to. The app reads
# the code out of the redirect itself and never opens this address, so it
# only has to be one the server has on its list.
REDIRECT_URI = "http://127.0.0.1/callback"
# The path the server hands the code back on when the app runs in a browser.
# The same constant is in the server's SecurityConfig.
WEB_REDIRECT_PATH = "/signin/code"
# The app's push key, from the Push section of the Codename One console.
# Empty, the app registers for no notifications: everything still works, and
# a phone in a pocket simply hears nothing until it is opened.
PUSH_APP_KEY = ""
# Google's published test ad units. They always fill, never pay, and are safe
# to click; replace them with your own AdMob units before release.
REWARDED_AD_UNIT = "ca-app-pub-3940256099942544/5224354917"
INTERSTITIAL_AD_UNIT = "ca-app-pub-3940256099942544/1033173712"
BANNER_AD_UNIT = "ca-app-pub-3940256099942544/6300978111"
# The store products, as configured in App Store Connect and the Play
# Console. The server's Catalog names the same ones.
SKU_COINS_SMALL = "papercut.coins.small"
SKU_COINS_LARGE = "papercut.coins.large"

SERVER_KEY = "papercut.server"
MODE_KEY = "papercut.mode"
MODE_OWNER_KEY = "papercut.mode.owner"


def _http(text):
    # Compared without folding the case: a scheme is ASCII, and lower() of a
    # whole URL is not what is meant.
    t = text[:8].lower()
    return t.startswith("http://") or t.startswith("https://")


def serverUrl():
    """The server's address, with no trailing slash.

    A ``papercut.server.url`` system property wins, which is what the tests
    use; then the address saved from the settings screen; then, in a
    browser, the address the page came from, since the server that hosts the
    app is the server it talks to; then DEFAULT_SERVER.
    """
    url = System.getProperty("papercut.server.url")
    if not url:
        origin = pageOrigin()
        # In a browser it is always the page's own server: see
        # serverSwitchable(). An address saved before that is ignored.
        url = origin if origin is not None else Preferences.get(SERVER_KEY, DEFAULT_SERVER)
    return _clean(url)


def serverSwitchable():
    """Whether the app may be pointed at another server.

    Not in a browser: there the authorization code is sent back to the
    page's own server (redirectUri), and another server has not registered
    that address as one of its own, so every sign-in after a switch would be
    refused.
    """
    return pageOrigin() is None


def pageOrigin():
    """The origin of the page the app runs in, or None outside a browser."""
    origin = CN.getProperty("browser.window.location.origin", None)
    if origin is None or not _http(origin):
        return None
    return _clean(origin)


def redirectUri():
    """Where the server is asked to send the authorization code.

    The installed app names the loopback address and reads the code off the
    redirect without following it. A browser follows a redirect itself, so
    there the code is sent to the server the page came from, which hands it
    back.
    """
    origin = pageOrigin()
    return REDIRECT_URI if origin is None else origin + WEB_REDIRECT_PATH


def setServerUrl(url):
    Preferences.set(SERVER_KEY, _clean(url))


def mode(owner):
    """The mode ``owner`` chose last -- ``player`` or ``admin`` -- or empty.

    Empty also when the choice on record is someone else's. A choice
    recorded with no name is anyone's: that is how a test puts the app in a
    mode before it signs in.
    """
    chosenBy = Preferences.get(MODE_OWNER_KEY, "")
    if chosenBy and chosenBy != owner:
        return ""
    return Preferences.get(MODE_KEY, "")


def setMode(mode, username=""):
    """Records ``mode`` as chosen by ``username`` (anyone, when empty)."""
    Preferences.set(MODE_KEY, mode or "")
    Preferences.set(MODE_OWNER_KEY, username or "")


def sameServer(url, current):
    """Whether ``url`` names the server ``current`` does, as stored."""
    return _clean(url) == current


def openedForDaily():
    """True when the app was opened from the daily-run push or a papercut://daily link."""
    link = CN.getProperty("AppArg", None)
    return link is not None and "daily" in link


def _clean(url):
    text = (url or "").strip()
    while text.endswith("/"):
        text = text[:-1]
    if not text:
        return DEFAULT_SERVER
    if not _http(text):
        text = "http://" + text
    return text
