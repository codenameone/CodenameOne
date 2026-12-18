"""What the user has chosen in Settings.

Every screen reads and writes a preference through this module and through
nothing else, so where the values live is decided in one place. Today that is
the device: ``Preferences``. A server that keeps the same values for the
account plugs in at ``onChange``: it is told the name of each value as it
changes, and puts the account's values in with the setters when it has fetched
them."""
from java.com.codename1.io import Preferences

LANGUAGE = "language"
THEME = "theme"
UNITS = "units"
NOTIFY_CLASSES = "notifyBookings"
NOTIFY_RECEIPTS = "notifyReceipts"
NOTIFY_PROMOTIONS = "notifyPromotions"
PAYMENT_METHOD = "defaultPaymentMethodId"
QUIET_FROM = "quietFrom"
QUIET_TO = "quietTo"
# What the listener is told when the values change hands; see ownedBy.
OWNER = "owner"
_RECENTS_OWNER = "recentsOwner"

THEME_SYSTEM = "system"
THEME_LIGHT = "light"
THEME_DARK = "dark"
UNITS_KM = "km"
UNITS_MILES = "mi"
# The one way to pay that needs nothing set up.
PAYMENT_CASH = "cash"

_PREFIX = "slate.pref."
# The plain values that are a copy of the account's; see ownedBy.
_ACCOUNT_OWNED = (NOTIFY_CLASSES, NOTIFY_RECEIPTS, NOTIFY_PROMOTIONS, PAYMENT_METHOD, QUIET_FROM, QUIET_TO)

_listener = None


def onChange(told):
    """Names the one listener told of every change, with the value's name. A
    value put in by the listener itself is reported to it like any other, so a
    listener that stores what it is told must not answer by setting it again."""
    global _listener
    _listener = told


def language():
    """The language chosen, as its two-letter code; empty while the user has
    chosen none and the device's language decides."""
    return _text(LANGUAGE, "")


def setLanguage(code):
    _put(LANGUAGE, code)


def theme():
    return _text(THEME, THEME_SYSTEM)


def setTheme(value):
    _put(THEME, value)


def units():
    return _text(UNITS, UNITS_KM)


def setUnits(value):
    _put(UNITS, value)


def notifyBookings():
    return _flag(NOTIFY_CLASSES, True)


def setNotifyBookings(on):
    _put(NOTIFY_CLASSES, on)


def notifyReceipts():
    return _flag(NOTIFY_RECEIPTS, True)


def setNotifyReceipts(on):
    _put(NOTIFY_RECEIPTS, on)


def notifyPromotions():
    return _flag(NOTIFY_PROMOTIONS, False)


def setNotifyPromotions(on):
    _put(NOTIFY_PROMOTIONS, on)


def paymentMethod():
    """The id of the way the user pays unless they say otherwise."""
    return _text(PAYMENT_METHOD, PAYMENT_CASH)


def setPaymentMethod(id):
    _put(PAYMENT_METHOD, id)


def quietFrom():
    """The hour (0-23) from which no class reminder is shown."""
    return Preferences.get(_PREFIX + QUIET_FROM, 22)


def quietTo():
    """The hour (0-23) at which class reminders may be shown again."""
    return Preferences.get(_PREFIX + QUIET_TO, 7)


def setQuiet(start, end):
    if start != quietFrom() or end != quietTo():
        Preferences.set(_PREFIX + QUIET_FROM, start)
        Preferences.set(_PREFIX + QUIET_TO, end)
        _changed(QUIET_FROM)


def ownedBy(account):
    """The account the stored values now belong to. A different account than
    the last one forgets the values that are a copy of the previous account's,
    so they are not sent to the server as the new one's. The listener is told
    with OWNER; values dropped here were not changed by anyone."""
    owner = account or ""
    if owner == _text(_RECENTS_OWNER, ""):
        return
    for name in _ACCOUNT_OWNED:
        Preferences.delete(_PREFIX + name)
    Preferences.set(_PREFIX + _RECENTS_OWNER, owner)
    _changed(OWNER)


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
