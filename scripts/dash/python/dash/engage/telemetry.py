"""What the game reports about how it is played, through Codename One's
``Analytics``: screens, runs, the economy and sharing. Nothing is sent until
the player has said yes on the consent screen, and the vocabulary -- every
event and parameter -- is in this file."""
from java.com.codename1.analytics import (Analytics, AnalyticsConsent, AnalyticsEvent,
                                          CodenameOneAnalyticsProvider, LoggingAnalyticsProvider)
from java.com.codename1.ui import CN

_ACCOUNT = "account"
_RUN = "run"
_ECONOMY = "economy"

_started = False
_screen = None


def start():
    global _started
    if _started:
        return
    _started = True
    # The simulator logs what it would send instead of sending it.
    if CN.isSimulator():
        Analytics.addProvider(LoggingAnalyticsProvider())
    else:
        Analytics.addProvider(CodenameOneAnalyticsProvider())


def use(*providers):
    """Reports to ``providers`` only: a test's recorder."""
    global _started, _screen
    _started = True
    Analytics.clearProviders()
    for p in providers:
        Analytics.addProvider(p)
    _screen = None


def asked():
    return Analytics.getConsent() is not None


def allowed():
    c = Analytics.getConsent()
    return c is not None and c.isAnalytics()


def allow(yes):
    Analytics.setConsent(AnalyticsConsent.builder()
                         .analytics(yes)
                         .crashReporting(yes)
                         .personalization(False)
                         .adStorage(False)
                         .build())


def flush():
    Analytics.flush()


def screen(name):
    global _screen
    if name == _screen or not allowed():
        return
    Analytics.screen(name, _screen)
    _screen = name


def registered():
    _send(_ACCOUNT, "sign_up", "method", "password")


def signedIn():
    _send(_ACCOUNT, "login", "method", "password")


def runStarted(mode, level):
    _send(_RUN, "run_start", "mode", mode, "level", level)


def runEnded(mode, level, place, metres, crashed):
    _send(_RUN, "run_end", "mode", mode, "level", level, "place", place, "metres", metres,
          "crashed", "yes" if crashed else "no")


def levelPublished(pack):
    _send(_RUN, "level_published", "pack", pack)


def runnerChosen(runner):
    _send(_ECONOMY, "runner_chosen", "runner", runner)


def itemBought(item, currency):
    _send(_ECONOMY, "spend_virtual_currency", "item", item, "currency", currency)


def purchase(sku):
    _send(_ECONOMY, "purchase", "sku", sku)


def adWatched(placement):
    _send(_ECONOMY, "ad_reward", "placement", placement)


def challengeShared():
    _send(_ACCOUNT, "share", "content", "challenge")


def inviteSent(campaign):
    _send(_ACCOUNT, "share", "content", "invite", "campaign", campaign)


def inviteAccepted():
    _send(_ACCOUNT, "invite_accepted")


def pushOpened(campaign):
    _send(_ACCOUNT, "push_open", "campaign", campaign)


def describe(level, trophies):
    """Bands rather than numbers: enough to split a report by, too coarse to
    single anybody out."""
    if not allowed():
        return
    Analytics.setUserProperty("level_band", "1-4" if level < 5 else "5-9" if level < 10 else "10+")
    Analytics.setUserProperty("trophy_band", "0-99" if trophies < 100 else "100-499" if trophies < 500 else "500+")


def _send(category, name, *pairs):
    if not allowed():
        return
    event = AnalyticsEvent.create(name).category(category)
    i = 0
    while i + 1 < len(pairs):
        event.param(str(pairs[i]), pairs[i + 1])
        i += 2
    Analytics.event(event.build())
