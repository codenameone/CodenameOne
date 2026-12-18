"""What the app reports about its own use, and only after the person said it
may: which screens are used and how, never what anyone wrote or who they
wrote to. Every report goes through ``_send``."""
from java.com.codename1.analytics import (Analytics, AnalyticsConsent, AnalyticsEvent,
                                          CodenameOneAnalyticsProvider, LoggingAnalyticsProvider)
from java.com.codename1.ui import CN

_ACCOUNT = "account"
_MESSAGING = "messaging"
_CALLS = "calls"
_ADMIN = "admin"
_SETTINGS = "settings"


class _State:
    screen = None
    showing = None
    role = None
    described = None
    started = False


_s = _State()


def start():
    """Starts reporting: to the log in the simulator, to Codename One's
    analytics on a device. Nothing is sent until the person has said yes."""
    if _s.started:
        return
    _s.started = True
    if CN.isSimulator():
        Analytics.addProvider(LoggingAnalyticsProvider())
    else:
        Analytics.addProvider(CodenameOneAnalyticsProvider())


def use(*providers):
    """Replaces the providers, for a test."""
    _s.started = True
    Analytics.clearProviders()
    for provider in providers:
        Analytics.addProvider(provider)
    _s.screen = None
    _s.described = None


# --------------------------------------------------------------- consent

def asked():
    return Analytics.getConsent() is not None


def allowed():
    consent = Analytics.getConsent()
    return consent is not None and consent.isAnalytics()


def allow(yes):
    was = allowed()
    Analytics.setConsent(AnalyticsConsent.builder()
                         .analytics(yes)
                         .crashReporting(yes)
                         .personalization(False)
                         .adStorage(False)
                         .build())
    if yes and not was:
        # What was dropped while the answer was no: who is using the app,
        # in the two words kept about them, and the screen they are on.
        _s.screen = None
        _s.described = None
        _describe()
        if _s.showing is not None:
            screen(_s.showing)


def unask():
    Analytics.setConsent(None)


def forget():
    # What is waiting was gathered under the id that is about to go, and
    # is sent under it.
    Analytics.flush()
    Analytics.resetClientId()
    Analytics.setConsent(None)
    _s.role = None
    _s.screen = None
    _s.described = None


def flush():
    Analytics.flush()


# ------------------------------------------------------- screens and who

def screen(name):
    if name is None or len(name) == 0:
        return
    _s.showing = name
    if name == _s.screen or not allowed():
        return
    Analytics.screen(name, _s.screen)
    _s.screen = name


def role(mode):
    _s.role = mode
    _describe()


def _describe():
    if _s.role is None or not allowed():
        return
    from parley.ui import lang
    language = lang.current()
    now = _s.role + "/" + language
    if now != _s.described:
        _s.described = now
        Analytics.setUserProperty("role", _s.role)
        Analytics.setUserProperty("language", language)


# --------------------------------------------------------------- account

def signedIn():
    _send(_ACCOUNT, "login", "method", "password")


def signedOut(reason):
    _send(_ACCOUNT, "logout", "reason", reason)
    _s.role = None


def registered():
    _send(_ACCOUNT, "sign_up", "method", "password")


def phoneVerified():
    _send(_ACCOUNT, "phone_verified")


# ------------------------------------------------------------- messaging

def messageSent(kind, group):
    _send(_MESSAGING, "message_sent", "kind", kind, "to", "group" if group else "direct")


def groupCreated(members):
    _send(_MESSAGING, "group_created", "size", _bracket(members))


def inviteShared():
    _send(_MESSAGING, "invite_shared")


def timerChanged(seconds):
    if seconds == 0:
        length = "off"
    elif seconds < 3600:
        length = "minutes"
    elif seconds < 86400:
        length = "hours"
    elif seconds < 604800:
        length = "days"
    else:
        length = "weeks"
    _send(_MESSAGING, "disappearing_changed", "timer", length)


def safetyNumberViewed():
    _send(_MESSAGING, "safety_number_viewed")


def reported():
    _send(_MESSAGING, "report_filed")


def blocked(on):
    _send(_MESSAGING, "contact_blocked" if on else "contact_unblocked")


def bridgeLinked(network):
    _send(_MESSAGING, "bridge_linked", "network", network)


# ----------------------------------------------------------------- calls

def callStarted(video):
    _send(_CALLS, "call_started", "media", "video" if video else "audio")


def callEnded(answered, seconds):
    if not answered:
        length = "none"
    elif seconds < 60:
        length = "under_1_min"
    elif seconds < 600:
        length = "1_to_10_min"
    else:
        length = "over_10_min"
    _send(_CALLS, "call_ended", "answered", "yes" if answered else "no", "length", length)


# ----------------------------------------------------------------- admin

def reportResolved(outcome):
    _send(_ADMIN, "admin_report_resolved", "outcome", outcome)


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
    if failed is not None:
        Analytics.crash(failed, type(failed).__name__, False)


def _bracket(count):
    if count < 3:
        return "2"
    if count < 6:
        return "3_to_5"
    if count < 11:
        return "6_to_10"
    if count < 51:
        return "11_to_50"
    return "over_50"


def _send(category, name, *pairs):
    """Reports ``name`` with ``pairs``: a parameter's name, then its value."""
    event = AnalyticsEvent.create(name).category(category)
    i = 0
    while i + 1 < len(pairs):
        event.param(str(pairs[i]), pairs[i + 1])
        i += 2
    Analytics.event(event.build())
