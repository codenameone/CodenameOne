"""The few things about the game that are settings and not code."""
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.java.lang import System

# Where the server is when nothing says otherwise: one started on this
# machine. The settings screen can point a build at another.
DEFAULT_SERVER = "http://localhost:8080"
# The id the server knows this app by (the server's SecurityConfig has it).
CLIENT_ID = "dash-app"
REDIRECT_URI = "http://127.0.0.1/callback"
WEB_REDIRECT_PATH = "/signin/code"
# The app's push key from the console; empty registers for nothing.
PUSH_APP_KEY = ""
ANALYTICS_CONSOLE = "https://cloud.codenameone.com/console/analytics"

# Google's published test units: they always fill, and never pay.
REWARDED_AD_UNIT = "ca-app-pub-3940256099942544/5224354917"
INTERSTITIAL_AD_UNIT = "ca-app-pub-3940256099942544/1033173712"
BANNER_AD_UNIT = "ca-app-pub-3940256099942544/6300978111"
SKU_GEMS_80 = "dash.gems_80"
SKU_GEMS_500 = "dash.gems_500"
SKU_ROYAL_PASS = "dash.royal_pass"

_SERVER_KEY = "dash.server"
_MODE_KEY = "dash.mode"
_MODE_OWNER_KEY = "dash.mode.owner"


def _http(text):
    # Only the scheme is folded: a scheme is ASCII.
    t = text[:8].lower()
    return t.startswith("http://") or t.startswith("https://")


def serverUrl():
    """The server's address, without a trailing slash: the ``dash.server.url``
    property (the tests), the page's own origin in a browser, the address saved
    in Settings, or DEFAULT_SERVER."""
    url = System.getProperty("dash.server.url")
    if not url:
        origin = pageOrigin()
        url = origin if origin is not None else Preferences.get(_SERVER_KEY, DEFAULT_SERVER)
    return _clean(url)


def serverSwitchable():
    """In a browser the server is the one that served the page."""
    return pageOrigin() is None


def pageOrigin():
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
    """``player`` or ``admin`` as ``owner`` chose last; empty when none was
    chosen, or someone else chose it."""
    chosenBy = Preferences.get(_MODE_OWNER_KEY, "")
    if chosenBy and chosenBy != owner:
        return ""
    return Preferences.get(_MODE_KEY, "")


def setMode(mode, username=""):
    Preferences.set(_MODE_KEY, mode or "")
    Preferences.set(_MODE_OWNER_KEY, username or "")


def sameServer(url, current):
    return _clean(url) == current


def challengeCode():
    """The challenge a link opened the game with (``?challenge=CODE``)."""
    return _linkParameter("challenge")


def packId():
    """The level pack a shared link opened the game with (``?pack=ID``)."""
    return _linkParameter("pack")


def packLink(id):
    origin = pageOrigin()
    return (serverUrl() if origin is None else origin) + "/?pack=" + id


def _linkParameter(name):
    key = name + "="
    link = CN.getProperty("browser.window.location.href", None)
    if link is None or key not in link:
        link = CN.getProperty("AppArg", None)
    if link is None:
        return None
    at = link.find(key)
    if at < 0:
        return None
    end = at + len(key)
    while end < len(link) and link[end] != "&" and link[end] != "#":
        end += 1
    code = link[at + len(key):end]
    return code or None


def _clean(url):
    text = (url or "").strip()
    while text.endswith("/"):
        text = text[:-1]
    if not text:
        return DEFAULT_SERVER
    if not _http(text):
        text = "http://" + text
    return text
