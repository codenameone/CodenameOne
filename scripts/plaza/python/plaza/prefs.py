"""What the user has chosen in Settings.

Every screen reads and writes a preference through this module and through
nothing else, so where the values live is decided in one place. Today that is
the device: ``Preferences``, which survives a restart and is gone with the
app. A server that keeps the same values for the account plugs in at
``onChange``: it is told the name of each value as it changes, and puts the
account's values in with the setters when it has fetched them. No screen has
to change for that.
"""
from java.com.codename1.io import Preferences

LANGUAGE = "language"
THEME = "theme"
NOTIFY_REPLIES = "notifyReplies"
NOTIFY_REACTIONS = "notifyReactions"
NOTIFY_FOLLOWS = "notifyFollows"
NOTIFY_MENTIONS = "notifyMentions"
PRIVATE_ACCOUNT = "privateAccount"
SHOW_SENSITIVE = "showSensitive"
# Whose the account values are: see ownedBy.
_OWNER = "owner"

THEME_SYSTEM = "system"
THEME_LIGHT = "light"
THEME_DARK = "dark"

_PREFIX = "plaza.pref."
# The plain values that are a copy of the account's; see ownedBy.
_ACCOUNT_OWNED = (NOTIFY_REPLIES, NOTIFY_REACTIONS, NOTIFY_FOLLOWS, NOTIFY_MENTIONS, PRIVATE_ACCOUNT,
                  SHOW_SENSITIVE)

_listener = None


def onChange(told):
    """Names the one listener told of every change, with the value's name. A
    value put in by the listener itself is reported to it like any other, so a
    listener that stores what it is told must not answer by setting it again."""
    global _listener
    _listener = told


# ------------------------------------------------------------ appearance

def language():
    """The language chosen, as its two-letter code; empty while the user has
    chosen none and the device's language decides."""
    return _text(LANGUAGE, "")


def setLanguage(code):
    _put(LANGUAGE, code)


def theme():
    """THEME_SYSTEM, THEME_LIGHT or THEME_DARK."""
    return _text(THEME, THEME_SYSTEM)


def setTheme(value):
    _put(THEME, value)


# --------------------------------------------------------- notifications

def notifyReplies():
    return _flag(NOTIFY_REPLIES, True)


def setNotifyReplies(on):
    _put(NOTIFY_REPLIES, on)


def notifyReactions():
    return _flag(NOTIFY_REACTIONS, True)


def setNotifyReactions(on):
    _put(NOTIFY_REACTIONS, on)


def notifyFollows():
    return _flag(NOTIFY_FOLLOWS, True)


def setNotifyFollows(on):
    _put(NOTIFY_FOLLOWS, on)


def notifyMentions():
    return _flag(NOTIFY_MENTIONS, True)


def setNotifyMentions(on):
    _put(NOTIFY_MENTIONS, on)


# --------------------------------------------------------------- privacy

def privateAccount():
    """Whether only approved followers see this account's posts."""
    return _flag(PRIVATE_ACCOUNT, False)


def setPrivateAccount(on):
    _put(PRIVATE_ACCOUNT, on)


def showSensitive():
    """Whether posts marked sensitive are shown without a warning."""
    return _flag(SHOW_SENSITIVE, False)


def setShowSensitive(on):
    _put(SHOW_SENSITIVE, on)


def ownedBy(account):
    """Says whose device this is now, by the name they signed in with; empty
    for nobody. When the account changes, the copy of everything the account
    keeps on the server is dropped and not shown to the next: it is replaced
    when the new account's values arrive, but they may not arrive, and then the
    last person's would be on screen and go out with the next save as the new
    person's own. How the app looks (language, theme) is the device's and
    stays. The same account signing in again finds its own still there.

    The listener is not told: values dropped here were not changed by anyone,
    and reported they would be saved over the new account's."""
    owner = account or ""
    if owner == _text(_OWNER, ""):
        return
    for name in _ACCOUNT_OWNED:
        Preferences.delete(_PREFIX + name)
    Preferences.set(_PREFIX + _OWNER, owner)


# ------------------------------------------------------------- the store

def _text(name, fallback):
    return Preferences.get(_PREFIX + name, fallback)


def _flag(name, fallback):
    return Preferences.get(_PREFIX + name, fallback)


def _put(name, value):
    if isinstance(value, bool):
        # Compared with the opposite as the fallback, so a value never stored
        # is stored the first time whatever it is.
        if _flag(name, not value) != value:
            Preferences.set(_PREFIX + name, value)
            _changed(name)
        return
    wanted = "" if value is None else value.strip()
    if wanted != _text(name, None):
        Preferences.set(_PREFIX + name, wanted)
        _changed(name)


def _changed(name):
    if _listener is not None:
        _listener(name)
