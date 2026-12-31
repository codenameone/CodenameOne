"""What the user has chosen in Settings.

Every screen reads and writes a preference through this module and through
nothing else, so where the values live is decided in one place: the device's
``Preferences``, which survives a restart. The account keeps the same values
on the server; ``account`` listens at onChange and sends each one as it
changes, and puts the account's values in with the setters when it has
fetched them.
"""
from java.com.codename1.io import Preferences

LANGUAGE = "language"
THEME = "theme"
NOTIFY_ASSIGNMENTS = "notifyAssignments"
NOTIFY_SCHEDULE = "notifyScheduleChanges"
CALENDAR_SYNC = "calendarSync"
AI_ASSIST = "aiAssist"
# The ids of the events this device put in the calendar, by job.
CALENDAR_EVENTS = "calendarEvents"
# The events whose jobs are over, which stay in the calendar until the account goes.
_CALENDAR_PAST = "calendarPast"
# The events still to be taken out of the calendar. They are nobody's settings,
# so they outlast the account they are of.
_CALENDAR_LEFT = "calendarLeft"
_OWNER = "owner"
# Set once the server gave the values of the account they belong to.
_ACCOUNT_SEEN = "accountSeen"

THEME_SYSTEM = "system"
THEME_LIGHT = "light"
THEME_DARK = "dark"

_PREFIX = "fieldline.pref."
# The plain values that are a copy of the account's; see ownedBy.
_ACCOUNT_OWNED = (NOTIFY_ASSIGNMENTS, NOTIFY_SCHEDULE, CALENDAR_SYNC, AI_ASSIST, CALENDAR_EVENTS,
                  _CALENDAR_PAST, _ACCOUNT_SEEN)

_listener = None


def onChange(told):
    """Names the one listener told of every change, with the value's name. A
    value put in by the listener itself is reported to it like any other, so
    a listener that stores what it is told must not answer by setting the
    value again."""
    global _listener
    _listener = told


# -------------------------------------------------------------- appearance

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


# ------------------------------------------------------------------- work

def notifyAssignments():
    """Told when a job is assigned to them."""
    return _flag(NOTIFY_ASSIGNMENTS, True)


def setNotifyAssignments(on):
    _putFlag(NOTIFY_ASSIGNMENTS, on)


def notifyScheduleChanges():
    """Told when the scheduler moves their work."""
    return _flag(NOTIFY_SCHEDULE, True)


def setNotifyScheduleChanges(on):
    _putFlag(NOTIFY_SCHEDULE, on)


def calendarSync():
    """Whether the day's jobs are copied into the device's calendar."""
    return _flag(CALENDAR_SYNC, False)


def setCalendarSync(on):
    _putFlag(CALENDAR_SYNC, on)


def aiAssist():
    """Whether photos are diagnosed by the assistant as they are taken."""
    return _flag(AI_ASSIST, True)


def setAiAssist(on):
    _putFlag(AI_ASSIST, on)


def calendarEvents():
    """The calendar events this device made, as ``jobId=eventId`` lines. Kept
    on the device alone: another phone has its own calendar."""
    return _text(CALENDAR_EVENTS, "")


def setCalendarEvents(lines):
    Preferences.set(_PREFIX + CALENDAR_EVENTS, lines or "")


def calendarPast():
    """The events of jobs that are over, a line each."""
    return _text(_CALENDAR_PAST, "")


def setCalendarPast(lines):
    Preferences.set(_PREFIX + _CALENDAR_PAST, lines)


def calendarLeft():
    """The events that are to go and have not been deleted yet, a line each."""
    return _text(_CALENDAR_LEFT, "")


def setCalendarLeft(lines):
    Preferences.set(_PREFIX + _CALENDAR_LEFT, lines)


def ownedBy(account):
    """Says whose device this is now; empty for nobody. When the account
    changes, the copy of the last account's settings is dropped, so the next
    person never sends it as their own. How the app looks stays."""
    owner = account or ""
    if owner == _text(_OWNER, ""):
        return
    # The events themselves, while it is known which they are.
    from fieldline.field import calendarsync
    calendarsync.clear()
    for name in _ACCOUNT_OWNED:
        Preferences.delete(_PREFIX + name)
    Preferences.set(_PREFIX + _OWNER, owner)


def isAccountSeen():
    """Whether the values here are the account's own, with what was changed
    since, and not only the defaults a new sign-in starts with."""
    return _flag(_ACCOUNT_SEEN, False)


def setAccountSeen():
    Preferences.set(_PREFIX + _ACCOUNT_SEEN, True)


# ------------------------------------------------------------- the store

def _text(name, fallback):
    return Preferences.get(_PREFIX + name, fallback)


def _flag(name, fallback):
    return Preferences.get(_PREFIX + name, fallback)


def _putText(name, value):
    wanted = (value or "").strip()
    if wanted != _text(name, None):
        Preferences.set(_PREFIX + name, wanted)
        _changed(name)


def _putFlag(name, value):
    # Compared with the opposite as the fallback, so a value never stored is
    # stored the first time whatever it is.
    value = bool(value)
    if _flag(name, not value) != value:
        Preferences.set(_PREFIX + name, value)
        _changed(name)


def _changed(name):
    if _listener is not None:
        _listener(name)
