"""What the user has chosen in Settings.

Every screen reads and writes a preference through this module and through
nothing else, so where the values live is decided in one place: the
device's ``Preferences``, which survives a restart. The account keeps the
same values on the server; ``account`` listens at ``onChange`` and sends each
one as it changes, and puts the account's values in with the setters when
it has fetched them.
"""
from java.com.codename1.io import Preferences

LANGUAGE = "language"
THEME = "theme"
NOTIFY_ASSIGNMENTS = "notifyReminders"
NOTIFY_SCHEDULE = "notifyLive"
WIFI_ONLY_MODEL = "wifiOnlyModel"
CLOUD_TUTOR = "cloudTutor"
_OWNER = "owner"

THEME_SYSTEM = "system"
THEME_LIGHT = "light"
THEME_DARK = "dark"

_PREFIX = "lingo.pref."
# The plain values that are a copy of the account's; see ownedBy.
_ACCOUNT_OWNED = (NOTIFY_ASSIGNMENTS, NOTIFY_SCHEDULE, WIFI_ONLY_MODEL, CLOUD_TUTOR)

_listener = None


def onChange(told):
    """Names the one listener told of every change, with the value's name. A
    value put in by the listener itself is reported to it like any other, so
    a listener that stores what it is told must not answer by setting the
    value again."""
    global _listener
    _listener = told


def language():
    """The language chosen, as its two-letter code; empty while the user has
    chosen none and the device's language decides."""
    return _text(LANGUAGE, "")


def setLanguage(code):
    _putText(LANGUAGE, code)


def theme():
    """THEME_SYSTEM, THEME_LIGHT or THEME_DARK."""
    return _text(THEME, THEME_SYSTEM)


def setTheme(theme):
    _putText(THEME, theme)


def notifyReminders():
    """Reminded to practise when today's goal is not done."""
    return _flag(NOTIFY_ASSIGNMENTS, True)


def setNotifyReminders(on):
    _putFlag(NOTIFY_ASSIGNMENTS, on)


def notifyLive():
    """Told when a live class they booked starts."""
    return _flag(NOTIFY_SCHEDULE, True)


def setNotifyLive(on):
    _putFlag(NOTIFY_SCHEDULE, on)


def wifiOnlyModel():
    """Whether the offline tutor waits for Wi-Fi before it downloads."""
    return _flag(WIFI_ONLY_MODEL, False)


def setWifiOnlyModel(on):
    _putFlag(WIFI_ONLY_MODEL, on)


def cloudTutor():
    """Whether a phone with no tutor of its own may send the conversation to
    the server's cloud tutor. Off until the learner turns it on, as the
    server's copy of the setting is."""
    return _flag(CLOUD_TUTOR, False)


def setCloudTutor(on):
    _putFlag(CLOUD_TUTOR, on)


def ownedBy(account):
    """Says whose device this is now; empty for nobody. When the account
    changes, the copy of the last account's settings is dropped, so the next
    person never sends it as their own. How the app looks stays."""
    owner = account or ""
    if owner == _text(_OWNER, ""):
        return
    for name in _ACCOUNT_OWNED:
        Preferences.delete(_PREFIX + name)
    Preferences.set(_PREFIX + _OWNER, owner)


def _text(name, fallback):
    return Preferences.get(_PREFIX + name, fallback)


def _flag(name, fallback):
    return Preferences.get(_PREFIX + name, fallback)


def _putText(name, value):
    wanted = (value or "").strip()
    # A fallback no stored value can equal, so a value never stored is
    # stored the first time, whatever it is.
    if wanted != _text(name, "\n"):
        Preferences.set(_PREFIX + name, wanted)
        _changed(name)


def _putFlag(name, value):
    # Compared with the opposite as the fallback, so a value never stored is
    # stored the first time whatever it is.
    if _flag(name, not value) != value:
        Preferences.set(_PREFIX + name, value)
        _changed(name)


def _changed(name):
    if _listener is not None:
        _listener(name)
