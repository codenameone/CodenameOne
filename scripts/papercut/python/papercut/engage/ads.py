"""Advertising, through ``com.codename1.ads``. Three placements, each the kind
players accept in a free game:

- Rewarded: opt in, watch, get coins. The server grants the coins and
  caps them per day, so a modified client gains nothing.
- Interstitial: between runs, at most every third one, never
  during play and never for a player who has bought ink.
- Banner: on the home screen only.

The ad network is a cn1lib (AdMob, AppLovin, ...) registered with
AdManager; this module names none of them. Where no network is installed
-- the simulator, the web build, a fork that has not added one yet -- a
rewarded ad is a short stand-in dialog, so the reward flow can be built and
tested end to end, and the other placements are simply absent.
"""
from java.com.codename1.ads import (AdConfig, AdFormat, AdListener, AdManager, BannerAd, InterstitialAd, RewardedAd,
                                    ServerSideVerificationOptions)
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Dialog
from java.com.codename1.ui.layouts import BorderLayout

from papercut import appconfig
from papercut.net import session

INTERSTITIAL_EVERY = 3
_runsSinceAd = 0


def start():
    if AdManager.getProvider() is not None:
        AdManager.initialize(AdConfig().testMode(True), lambda ready: None)


def rewarded(granted, unavailable):
    """Plays a rewarded ad and runs ``granted`` once the network says it was
    watched to the end."""
    if not AdManager.isInitialized() or not AdManager.isSupported(AdFormat.REWARDED):
        _standIn(granted)
        return
    ad = RewardedAd(appconfig.REWARDED_AD_UNIT)
    # Server-side verification: the network calls the game's server with
    # this user id, so a reward could be granted there and nowhere else.
    who = "" if session.user() is None else session.user().username()
    ad.setServerSideVerificationOptions(ServerSideVerificationOptions(who, "coins"))

    class Listener(AdListener):
        def onLoaded(self):
            ad.show(lambda reward: CN.callSerially(granted))

        def onFailedToLoad(self, error):
            CN.callSerially(unavailable)

    ad.setAdListener(Listener())
    ad.load()


def betweenRuns(adFree):
    """Called after every run; shows an interstitial every few."""
    global _runsSinceAd
    _runsSinceAd += 1
    if (adFree or _runsSinceAd < INTERSTITIAL_EVERY or not AdManager.isInitialized()
            or not AdManager.isSupported(AdFormat.INTERSTITIAL)):
        return
    _runsSinceAd = 0
    ad = InterstitialAd(appconfig.INTERSTITIAL_AD_UNIT)

    class Listener(AdListener):
        def onLoaded(self):
            ad.show()

    ad.setAdListener(Listener())
    ad.load()


def banner(adFree):
    """A banner for the home screen, or None where there is no network."""
    if adFree or not AdManager.isInitialized() or not AdManager.isSupported(AdFormat.BANNER):
        return None
    ad = BannerAd(appconfig.BANNER_AD_UNIT)
    ad.load()
    return ad


def _standIn(granted):
    d = Dialog("Sponsored", BorderLayout())
    d.setUIID("AdDialog")
    d.add(BorderLayout.CENTER,
          SpanLabel("An ad would play here. Install an ad network cn1lib to show real ones."))
    d.setTimeout(1500)
    d.show()
    granted()
