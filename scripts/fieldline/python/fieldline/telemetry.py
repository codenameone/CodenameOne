"""What the app reports about how it is used, and whether it may.

This is the only module that talks to ``com.codename1.analytics``. A screen
says what happened by calling one of the functions here, so the whole
vocabulary -- every event name and every parameter -- is in this file, and it
is here that the one rule is kept: nothing that says who someone is or where
they are ever goes into an event. No name, e-mail address, phone number,
address, position or job id; a count goes as the bracket it falls in. What is
known about the user is two things: the mode they are in and the language
they read.

Nothing is reported until the user has said yes. The library starts with
consent withheld and drops every call made without it, so a function here is
always safe to call. The answer is asked for once, after the first sign-in on
a device (asked(), ``ui.consentform``), can be changed in Settings at any
time (allow()), and is kept by the library on the device, in
``Preferences``, with the made-up id that tells one installation from the
next. Deleting the account forgets both (forget()).

On a device the reports go to Codename One's own service, which shows them
in the developer console. The simulator, which has no build identity, only
writes what it would have sent to the log.
"""
from java.com.codename1.analytics import (Analytics, AnalyticsConsent, AnalyticsEvent,
                                          CodenameOneAnalyticsProvider, LoggingAnalyticsProvider)
from java.com.codename1.ui import CN
from java.java.lang import Throwable

_ACCOUNT = "account"
_WORK = "work"
_DISPATCH = "dispatch"
_SETTINGS = "settings"

# The screen reported last, which the next one names as where it came from.
_screen = None
# The screen that is showing, reported or not.
_showing = None
_role = None
# The role and the language as they were last reported.
_described = None
_started = False


def start():
    """Says where the reports go. Called once, when the app starts."""
    global _started
    if _started:
        return
    _started = True
    if CN.isSimulator():
        Analytics.addProvider(LoggingAnalyticsProvider())
    else:
        Analytics.addProvider(CodenameOneAnalyticsProvider())


def use(*providers):
    """Sends the reports to ``providers`` and nowhere else. For a test, which
    wants to see what was reported and wants none of it to leave."""
    global _started, _screen, _described
    _started = True
    Analytics.clearProviders()
    for provider in providers:
        Analytics.addProvider(provider)
    _screen = None
    _described = None


# --------------------------------------------------------------- consent

def asked():
    """Whether the user has answered, either way."""
    return Analytics.getConsent() is not None


def allowed():
    """Whether the user said yes."""
    consent = Analytics.getConsent()
    return consent is not None and consent.isAnalytics()


def allow(yes):
    """Records the user's answer. A yes covers how the app is used and the
    errors it runs into; nothing here follows a person or serves an
    advertisement, and those are never granted."""
    global _screen, _described
    was = allowed()
    Analytics.setConsent(AnalyticsConsent.builder()
                         .analytics(yes)
                         .crashReporting(yes)
                         .personalization(False)
                         .adStorage(False)
                         .build())
    if yes and not was:
        # What was dropped while the answer was no: who is using the app, in
        # the two words kept about them, and the screen they are on.
        _screen = None
        _described = None
        _describe()
        if _showing is not None:
            screen(_showing)


def unask():
    """Takes the answer back, so that it is asked for again."""
    Analytics.setConsent(None)


def forget():
    """The account is gone: the installation gets a new id, which cuts what is
    reported from now on from everything reported before, and whoever signs
    in next is asked for themselves."""
    global _role, _screen, _described
    # What is waiting was gathered under the id that is about to go, and is
    # sent under it.
    Analytics.flush()
    Analytics.resetClientId()
    Analytics.setConsent(None)
    _role = None
    _screen = None
    _described = None


def flush():
    """Sends what is waiting. Reports are gathered and sent a batch at a
    time; this is for when the app is put away."""
    Analytics.flush()


# ------------------------------------------------------- screens and who

def screen(name):
    """A screen is showing. ``name`` is the one the screen was built with,
    which is not translated and does not change with its title."""
    global _showing, _screen
    if not name:
        return
    _showing = name
    if name == _screen or not allowed():
        return
    Analytics.screen(name, _screen)
    _screen = name


def role(mode):
    """The user is in ``mode``: field or dispatch."""
    global _role
    _role = mode
    _describe()


def _describe():
    # Reports the role and the language, when either is news: the home
    # screen is built again for every change of look, and says its mode each
    # time.
    global _described
    if _role is None or not allowed():
        return
    from fieldline.ui import lang
    language = lang.current()
    now = _role + "/" + language
    if now != _described:
        _described = now
        Analytics.setUserProperty("role", _role)
        Analytics.setUserProperty("language", language)


# --------------------------------------------------------------- account

def signedIn():
    _send(_ACCOUNT, "login", "method", "password")


def signedOut(reason):
    """``reason`` is ``user`` when they chose to, ``expired`` when the session
    ended under them, ``deleted`` when the account was closed."""
    global _role
    _send(_ACCOUNT, "logout", "reason", reason)
    _role = None


def registered():
    _send(_ACCOUNT, "sign_up", "method", "password")


# ------------------------------------------------------------------- work

def jobStatus(status):
    """``status`` is the status the job moved to."""
    _send(_WORK, "job_status", "status", status)


def photoTaken():
    _send(_WORK, "photo_taken")


def photoDiagnosed():
    """The assistant had something to say about a photo taken here."""
    _send(_WORK, "photo_diagnosed")


def signed():
    _send(_WORK, "report_signed")


def assistantAsked(where):
    _send(_WORK, "assistant_asked", "where", where)


def timeOffRequested():
    _send(_WORK, "time_off_requested")


# --------------------------------------------------------------- dispatch

def optimized():
    _send(_DISPATCH, "schedule_optimized")


def jobMoved(applied):
    """``applied`` is whether the drag was kept, or only checked."""
    _send(_DISPATCH, "job_moved", "applied", bool(applied))


def absenceCovered():
    _send(_DISPATCH, "absence_covered")


# -------------------------------------------------------------- settings

def languageChanged(code):
    _send(_SETTINGS, "language_changed", "language", code)
    _describe()


def themeChanged(theme):
    _send(_SETTINGS, "theme_changed", "theme", theme)


# ---------------------------------------------------------------- errors

def error(failed):
    """Something failed that the app caught and carried on from. Only what
    kind of failure it was is reported: a message can quote what the user
    typed, or the file it was reading."""
    if isinstance(failed, Throwable):
        Analytics.crash(failed, failed.getClass().getName(), False)
    elif failed is not None:
        kind = type(failed).__name__
        Analytics.crash(Throwable(kind), kind, False)


def _send(category, name, *pairs):
    # Reports ``name`` with ``pairs``: a parameter's name, then its value.
    event = AnalyticsEvent.create(name).category(category)
    i = 0
    while i + 1 < len(pairs):
        event.param(pairs[i], pairs[i + 1])
        i += 2
    Analytics.event(event.build())
