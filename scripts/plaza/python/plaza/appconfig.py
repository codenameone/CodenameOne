"""The few things about the app that are settings and not code."""
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.java.lang import System

# Where the server is when nothing says otherwise: a server started on this
# machine with ``cn1:backend``. Change this to your deployment's address
# before you ship; until then the settings screen can point a build at
# another server, which is how a phone reaches a laptop on the same network.
DEFAULT_SERVER = "http://localhost:8080"
# The id the server knows this app by (the server's SecurityConfig has it).
CLIENT_ID = "plaza-app"
# The address the server hands the authorization code back to. The app reads
# the code out of the redirect itself and never opens this address.
DEFAULT_LAT = 37.8080
DEFAULT_LNG = -122.4120
REDIRECT_URI = "http://127.0.0.1/callback"
# The path the server hands the code back on when the app runs in a browser.
WEB_REDIRECT_PATH = "/signin/code"
# The app's push key, from the Push section of the Codename One console.
# Empty, the app registers for no notifications.
PUSH_APP_KEY = ""

_SERVER_KEY = "plaza.server"
_MODE_KEY = "plaza.mode"
_MODE_OWNER_KEY = "plaza.mode.owner"


def _http(text):
    # Only the scheme is folded: a scheme is ASCII.
    t = text[:8].lower()
    return t.startswith("http://") or t.startswith("https://")


def serverUrl():
    """The server's address, with no trailing slash: the ``plaza.server.url``
    property (the tests), the page's own origin in a browser, the address saved
    in Settings, or DEFAULT_SERVER."""
    url = System.getProperty("plaza.server.url")
    if not url:
        origin = pageOrigin()
        # In a browser it is always the page's own server.
        url = origin if origin is not None else Preferences.get(_SERVER_KEY, DEFAULT_SERVER)
    return _clean(url)


def serverSwitchable():
    """Not in a browser: there the authorization code is sent back to the
    page's own server."""
    return pageOrigin() is None


def pageOrigin():
    """``https://host`` of the page the app runs in, or None."""
    origin = CN.getProperty("browser.window.location.origin", None)
    if origin is None or not _http(origin):
        return None
    return _clean(origin)


def redirectUri():
    origin = pageOrigin()
    return REDIRECT_URI if origin is None else origin + WEB_REDIRECT_PATH


def setServerUrl(url):
    Preferences.set(_SERVER_KEY, _clean(url))


def mode(owner):
    """``client``, ``provider`` or ``owner`` as ``owner`` chose last; empty
    when none was chosen, or someone else chose it. A choice recorded with no
    name is anyone's: how a test puts the app in a mode before it signs in."""
    chosenBy = Preferences.get(_MODE_OWNER_KEY, "")
    if chosenBy and chosenBy != owner:
        return ""
    return Preferences.get(_MODE_KEY, "")


def setMode(mode, username=""):
    Preferences.set(_MODE_KEY, mode or "")
    Preferences.set(_MODE_OWNER_KEY, username or "")


def sameServer(url, current):
    return _clean(url) == current


def _clean(url):
    text = "" if url is None else url.strip()
    while text.endswith("/"):
        text = text[:-1]
    if not text:
        return DEFAULT_SERVER
    if not _http(text):
        text = "http://" + text
    return text
