"""The few things about the app that are settings and not code: where the
server is, the sign-in client, and which mode (chats or admin) the app opens in."""
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.java.lang import System

DEFAULT_SERVER = "http://localhost:8080"
CLIENT_ID = "parley-app"
REDIRECT_URI = "http://127.0.0.1/callback"
WEB_REDIRECT_PATH = "/signin/code"
# The key the push service knows this app by; empty until one is issued.
PUSH_APP_KEY = ""
# Where the device stands when it has no fix: the middle of the bundled map.
DEFAULT_LAT = 37.8080
DEFAULT_LNG = -122.4120
_SERVER_KEY = "parley.server"
_MODE_KEY = "parley.mode"
_MODE_OWNER_KEY = "parley.mode.owner"


def serverUrl():
    url = System.getProperty("parley.server.url")
    if url is None or len(url) == 0:
        origin = pageOrigin()
        # In a browser it is always the page's own server: see
        # serverSwitchable(). An address saved before that is ignored.
        url = origin if origin is not None else Preferences.get(_SERVER_KEY, DEFAULT_SERVER)
    return _clean(url)


def serverSwitchable():
    return pageOrigin() is None


def pageOrigin():
    origin = CN.getProperty("browser.window.location.origin", None)
    if origin is None or not (origin[:7].lower() == "http://" or origin[:8].lower() == "https://"):
        return None
    return _clean(origin)


def redirectUri():
    origin = pageOrigin()
    return REDIRECT_URI if origin is None else origin + WEB_REDIRECT_PATH


def setServerUrl(url):
    Preferences.set(_SERVER_KEY, _clean(url))


def mode(owner):
    """The mode chosen on this device, "" when another account chose it."""
    chosenBy = Preferences.get(_MODE_OWNER_KEY, "")
    if len(chosenBy) > 0 and chosenBy != owner:
        return ""
    return Preferences.get(_MODE_KEY, "")


def setMode(mode, username=""):
    Preferences.set(_MODE_KEY, "" if mode is None else mode)
    Preferences.set(_MODE_OWNER_KEY, "" if username is None else username)


def sameServer(url, current):
    return _clean(url) == current


def _clean(url):
    text = "" if url is None else url.strip()
    while text.endswith("/"):
        text = text[:-1]
    if len(text) == 0:
        return DEFAULT_SERVER
    # A scheme is ASCII: compared without the device's language folding it.
    if text[:7].lower() != "http://" and text[:8].lower() != "https://":
        text = "http://" + text
    return text
