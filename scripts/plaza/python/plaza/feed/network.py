"""The network the reader belongs to: its name, colours, post types and rules,
as the admin published them. Loaded once after sign-in and again when the
server says it changed."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui.plaf import UIManager

from plaza.net import api, session
from plaza.ui import brand

_current = None
_loading = False


def get():
    return _current


def load(done=None):
    global _loading
    if _loading:
        return
    _loading = True

    def found(network):
        global _current, _loading
        _loading = False
        _current = network
        _brand()
        if done is not None:
            done()

    def failed(status, message):
        global _loading
        _loading = False
        if done is not None:
            done()

    api.network().network(Net.to(found, failed))


def set(published):
    global _current
    _current = published
    _brand()


def _brand():
    if _current is not None and brand.apply(primary()):
        UIManager.getInstance().refreshTheme()


def forget():
    global _current
    _current = None


def frame(type, message):
    """A live frame: the network changed on the server."""
    from plaza.ui import nav
    if "network" != type or _current is None:
        return
    version = message.get("version")
    newer = int(version) if isinstance(version, (int, float)) else _current.version() + 1
    if newer <= _current.version():
        return

    def reloaded():
        if _current is not None and _current.version() >= newer:
            nav.home()

    load(reloaded)


def postable():
    """The post types the reader may write."""
    user = session.user()
    staff = user is not None and (user.moderator() or user.admin())
    out = []
    if _current is None or _current.postTypes() is None:
        return out
    for t in _current.postTypes():
        if not t.staffOnly() or staff:
            out.append(t)
    return out


def type(id):
    if _current is None or _current.postTypes() is None:
        return None
    for t in _current.postTypes():
        if t.id() == id:
            return t
    return None


def graph():
    """Whether people follow each other (anything but an open network)."""
    return _current is not None and "OPEN" != _current.relationship()


def comments():
    return _current is not None and "OFF" != _current.comments()


def threaded():
    return _current is not None and "THREADED" == _current.comments()


def groupName():
    noun = "group" if (_current is None or not _current.groupNoun()) else _current.groupNoun()
    out = noun[0].upper() + noun[1:]
    if noun[-1] != "s":
        out += "s"
    return out


def color(hex, fallback):
    if hex is None:
        return fallback
    text = hex[1:] if hex.startswith("#") else hex
    if len(text) != 6:
        return fallback
    for c in text:
        if c not in "0123456789abcdefABCDEF":
            return fallback
    return int(text, 16)


def primary():
    return color(None if _current is None else _current.primaryColor(), 0x1f5eff)


def accent():
    return color(None if _current is None else _current.accentColor(), 0xe0245e)
