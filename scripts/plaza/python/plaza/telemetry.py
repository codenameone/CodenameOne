"""What the app reports about how it is used, and whether it may.

This is the only module that talks to ``com.codename1.analytics``. A screen
says what happened by calling one of the functions here, so the whole
vocabulary -- every event name and every parameter -- is in this file, and it
is here that the one rule is kept: nothing that says who someone is or where
they are ever goes into an event. No name, e-mail address, phone number,
address, position, card number or booking id; an amount of money goes as the
bracket it falls in. What is known about the user is two things: the mode they
are in and the language they read.

Nothing is reported until the user has said yes. The library starts with
consent withheld and drops every call made without it, so a function here is
always safe to call. On a device the reports go to Codename One's own service;
the simulator only writes what it would have sent to the log."""
from java.com.codename1.analytics import (Analytics, AnalyticsConsent, AnalyticsEvent,
                                          CodenameOneAnalyticsProvider, LoggingAnalyticsProvider)
from java.com.codename1.ui import CN

_ACCOUNT = "account"
_SOCIAL = "social"
_ADMIN = "admin"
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
    """Sends the reports to ``providers`` and nowhere else: a test's recorder."""
    global _started, _screen, _described
    _started = True
    Analytics.clearProviders()
    for p in providers:
        Analytics.addProvider(p)
    _screen = None
    _described = None


# --------------------------------------------------------------- consent

def asked():
    """Whether the user has answered, either way."""
    return Analytics.getConsent() is not None


def allowed():
    c = Analytics.getConsent()
    return c is not None and c.isAnalytics()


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
    reported from now on from everything reported before, and whoever signs in
    next is asked for themselves."""
    global _role, _screen, _described
    # What is waiting was gathered under the id that is about to go.
    Analytics.flush()
    Analytics.resetClientId()
    Analytics.setConsent(None)
    _role = None
    _screen = None
    _described = None


def flush():
    """Sends what is waiting; for when the app is put away."""
    Analytics.flush()


# ------------------------------------------------------- screens and who

def screen(name):
    """A screen is showing. ``name`` is the one the screen was built with,
    which is not tranplazad and does not change with its title."""
    global _showing, _screen
    if not name:
        return
    _showing = name
    if name == _screen or not allowed():
        return
    Analytics.screen(name, _screen)
    _screen = name


def role(mode):
    """The user is in ``mode``: client, provider or owner."""
    global _role
    _role = mode
    _describe()


def _describe():
    """Reports the role and the language, when either is news: the home screen
    is built again for every change of look, and says its mode each time."""
    global _described
    if _role is None or not allowed():
        return
    from plaza.ui import lang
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
    """``user`` when they chose to, ``expired`` when the session ended under
    them, ``deleted`` when the account was closed."""
    global _role
    _send(_ACCOUNT, "logout", "reason", reason)
    _role = None


def registered():
    _send(_ACCOUNT, "sign_up", "method", "password")


def phoneVerified():
    _send(_ACCOUNT, "phone_verified")


# ---------------------------------------------------------------- social

def posted(withPhoto):
    _send(_SOCIAL, "post_created", "photo", withPhoto)


def reacted(kind):
    _send(_SOCIAL, "reaction_added", "kind", kind)


def followed(following):
    _send(_SOCIAL, "user_followed" if following else "user_unfollowed")


def reported():
    _send(_SOCIAL, "post_reported")


# ----------------------------------------------------------------- admin

def userFlagged(flagged):
    _send(_ADMIN, "admin_user_flagged" if flagged else "admin_user_unflagged")


def userBlocked(blocked):
    _send(_ADMIN, "admin_user_blocked" if blocked else "admin_user_unblocked")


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
    if failed is not None:
        Analytics.crash(failed, type(failed).__name__, False)


def _send(category, name, *pairs):
    """Reports ``name`` with ``pairs``: a parameter's name, then its value."""
    event = AnalyticsEvent.create(name).category(category)
    i = 0
    while i + 1 < len(pairs):
        event.param(str(pairs[i]), pairs[i + 1])
        i += 2
    Analytics.event(event.build())
