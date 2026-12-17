"""The few things about the app that are settings and not code: where the
server is, which hosts the app may talk to, and how quickly it locks."""
from java.com.codename1.ui import CN, Display
from java.java.lang import System
from java.java.util import Hashtable, Vector

RELEASE_SERVER = "https://api.bastion.example"
DEVELOPMENT_SERVER = "http://localhost:8080"
CLIENT_ID = "bastion-app"
REDIRECT_URI = "http://127.0.0.1/callback"
WEB_REDIRECT_PATH = "/signin/code"
# The only hosts a release build talks to, over https, with pinned keys.
ALLOWED_HOSTS = ("api.bastion.example",)
# Host, then the SHA-256 digests of the public keys its chain may carry.
PINS = (
    ("api.bastion.example",
     "REPLACE+WITH+THE+SERVERS+OWN+SPKI+SHA256+DIGEST=",
     "REPLACE+WITH+A+BACKUP+KEY+OR+ISSUING+CA+DIGEST="),
)
IDLE_LOCK_MILLIS = 2 * 60 * 1000
BACKGROUND_LOCK_MILLIS = 30 * 1000
CLIPBOARD_CLEAR_MILLIS = 60 * 1000


def serverUrl():
    url = System.getProperty("bastion.server.url")
    if url is None or len(url) == 0:
        origin = pageOrigin()
        if origin is not None:
            url = origin
        else:
            url = DEVELOPMENT_SERVER if developmentAllowed() else RELEASE_SERVER
    return _clean(url)


def developmentAllowed():
    """A loopback server is allowed only where nothing else could be meant:
    a test run, the simulator, or a page served from this machine."""
    testing = System.getProperty("bastion.server.url")
    if testing is not None and len(testing) > 0:
        return True
    if not Display.isInitialized():
        return False
    if CN.isSimulator():
        return True
    origin = pageOrigin()
    return origin is not None and isLoopback(hostOf(origin))


def _isHttp(url):
    lead = asciiLower(url[:8])
    return lead.startswith("http://") or lead.startswith("https://")


def pageOrigin():
    if not Display.isInitialized():
        return None
    origin = CN.getProperty("browser.window.location.origin", None)
    if origin is None or not _isHttp(origin):
        return None
    return _clean(origin)


def redirectUri():
    origin = pageOrigin()
    return REDIRECT_URI if origin is None else origin + WEB_REDIRECT_PATH


def isDevelopmentServer(url):
    return isLoopback(hostOf(url)) and developmentAllowed()


def isLoopback(host):
    return host in ("localhost", "127.0.0.1", "[::1]")


def isAllowedHost(host):
    return host in ALLOWED_HOSTS


def isHttps(url):
    return url is not None and asciiLower(url[:8]) == "https://"


def hostOf(url):
    """The host of an http(s) address, folded to lower case, or None."""
    if url is None:
        return None
    lead = asciiLower(url[:8])
    if lead.startswith("https://"):
        start = 8
    elif lead.startswith("http://"):
        start = 7
    else:
        return None
    end = start
    while end < len(url) and url[end] not in "/?#\\":
        end += 1
    authority = url[start:end]
    at = authority.rfind("@")
    host = authority[at + 1:] if at >= 0 else authority
    if host.startswith("["):
        close = host.find("]")
        if close < 0 or (close + 1 < len(host) and host[close + 1] != ":"):
            return None
        host = host[:close + 1]
    else:
        colon = host.find(":")
        if colon >= 0:
            host = host[:colon]
    if len(host) == 0:
        return None
    return asciiLower(host)


def pinTable():
    table = Hashtable()
    for row in PINS:
        pins = Vector()
        for pin in row[1:]:
            pins.addElement(pin)
        table.put(asciiLower(row[0]), pins)
    return table


def asciiLower(text):
    """Folds A-Z only: a host name compares the same whatever the locale."""
    out = []
    for c in text:
        if "A" <= c <= "Z":
            c = chr(ord(c) + 32)
        out.append(c)
    return "".join(out)


def _clean(url):
    text = "" if url is None else url.strip()
    while text.endswith("/"):
        text = text[:-1]
    if len(text) == 0:
        return DEVELOPMENT_SERVER if developmentAllowed() else RELEASE_SERVER
    if not _isHttp(text):
        text = "https://" + text
    return text
