"""What the person chose on this device: the language, the theme, the
notification and privacy switches. Some belong to the account and are kept
on the server too (Account); the rest are this device's own."""
from java.com.codename1.io import Preferences

LANGUAGE = "language"
THEME = "theme"
NOTIFY_MESSAGES = "notifyMessages"
NOTIFY_GROUPS = "notifyGroups"
NOTIFY_CALLS = "notifyCalls"
READ_RECEIPTS = "readReceipts"
TYPING = "typingIndicators"
LAST_SEEN = "lastSeen"
PROFILE_PHOTO = "profilePhoto"
DISAPPEARING = "disappearingSeconds"
SCREEN_SECURITY = "screenSecurity"
APP_LOCK = "appLock"
THEME_SYSTEM = "system"
THEME_LIGHT = "light"
THEME_DARK = "dark"
EVERYONE = "everyone"
CONTACTS = "contacts"
NOBODY = "nobody"
_PREFIX = "parley.pref."
_ACCOUNT_OWNED = (NOTIFY_MESSAGES, NOTIFY_GROUPS, NOTIFY_CALLS, READ_RECEIPTS, TYPING, LAST_SEEN,
                  PROFILE_PHOTO, DISAPPEARING, SCREEN_SECURITY, APP_LOCK)
_OWNER = "owner"
# What a value read from nothing is compared with: never a stored value.
_UNSET = "<unset>"


class _State:
    listener = None


_s = _State()


def onChange(told):
    """Tells ``told(name)`` which preference changed."""
    _s.listener = told


def language():
    return _text(LANGUAGE, "")


def setLanguage(code):
    _put(LANGUAGE, code)


def theme():
    return _text(THEME, THEME_SYSTEM)


def setTheme(value):
    _put(THEME, value)


def notifyMessages():
    return _flag(NOTIFY_MESSAGES, True)


def setNotifyMessages(on):
    _put(NOTIFY_MESSAGES, on)


def notifyGroups():
    return _flag(NOTIFY_GROUPS, True)


def setNotifyGroups(on):
    _put(NOTIFY_GROUPS, on)


def notifyCalls():
    return _flag(NOTIFY_CALLS, True)


def setNotifyCalls(on):
    _put(NOTIFY_CALLS, on)


def readReceipts():
    return _flag(READ_RECEIPTS, True)


def setReadReceipts(on):
    _put(READ_RECEIPTS, on)


def typingIndicators():
    return _flag(TYPING, True)


def setTypingIndicators(on):
    _put(TYPING, on)


def lastSeen():
    return _text(LAST_SEEN, EVERYONE)


def setLastSeen(who):
    _put(LAST_SEEN, who)


def profilePhoto():
    return _text(PROFILE_PHOTO, EVERYONE)


def setProfilePhoto(who):
    _put(PROFILE_PHOTO, who)


def disappearingSeconds():
    return Preferences.get(_PREFIX + DISAPPEARING, 0)


def setDisappearingSeconds(seconds):
    if seconds != disappearingSeconds():
        Preferences.set(_PREFIX + DISAPPEARING, seconds)
        _changed(DISAPPEARING)


def screenSecurity():
    return _flag(SCREEN_SECURITY, False)


def setScreenSecurity(on):
    _put(SCREEN_SECURITY, on)


def appLock():
    return _flag(APP_LOCK, False)


def setAppLock(on):
    _put(APP_LOCK, on)


def ownedBy(account):
    """Marks the account-owned preferences as ``account``'s: a different
    account signing in starts from the defaults, not the last one's."""
    owner = "" if account is None else account
    if owner == _text(_OWNER, ""):
        return
    for name in _ACCOUNT_OWNED:
        Preferences.delete(_PREFIX + name)
    Preferences.set(_PREFIX + _OWNER, owner)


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
    if wanted != _text(name, _UNSET):
        Preferences.set(_PREFIX + name, wanted)
        _changed(name)


def _changed(name):
    if _s.listener is not None:
        _s.listener(name)
