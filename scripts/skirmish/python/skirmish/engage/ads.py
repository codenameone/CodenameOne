"""Ads: a rewarded video for coins, an interstitial every third battle, and a
banner on the results. With no ad network installed a stand-in dialog plays
the rewarded ad's part, so the flow can be tried in the simulator."""
from java.com.codename1.ads import (AdConfig, AdFormat, AdListener, AdManager, BannerAd, InterstitialAd,
                                    RewardedAd, ServerSideVerificationOptions)
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Dialog
from java.com.codename1.ui.layouts import BorderLayout

from skirmish import appconfig
from skirmish.engage import telemetry
from skirmish.net import session

_INTERSTITIAL_EVERY = 3
_state = {"battlesSinceAd": 0}


def start():
    if AdManager.getProvider() is not None:
        AdManager.initialize(AdConfig().testMode(True), lambda ready: None)


class _Rewarded(AdListener):
    def __init__(self, ad, granted, unavailable):
        super().__init__()
        self._ad = ad
        self._granted = granted
        self._unavailable = unavailable

    def onLoaded(self):
        self._ad.show(lambda reward: CN.callSerially(self._granted))

    def onFailedToLoad(self, error):
        CN.callSerially(self._unavailable)


class _ShowWhenLoaded(AdListener):
    def __init__(self, ad):
        super().__init__()
        self._ad = ad

    def onLoaded(self):
        self._ad.show()


def rewarded(granted, unavailable):
    """Plays a rewarded ad; ``granted`` runs once it was watched through. The
    server credits the coins from the network's own callback, keyed by the
    player, never from this."""
    telemetry.adWatched("rewarded_offer")
    if not AdManager.isInitialized() or not AdManager.isSupported(AdFormat.REWARDED):
        _standIn(granted)
        return
    ad = RewardedAd(appconfig.REWARDED_AD_UNIT)
    who = "" if session.user() is None else session.user().username()
    ad.setServerSideVerificationOptions(ServerSideVerificationOptions(who, "coins"))
    ad.setAdListener(_Rewarded(ad, granted, unavailable))
    ad.load()


def betweenBattles(adFree):
    _state["battlesSinceAd"] += 1
    if (adFree or _state["battlesSinceAd"] < _INTERSTITIAL_EVERY or not AdManager.isInitialized()
            or not AdManager.isSupported(AdFormat.INTERSTITIAL)):
        return
    _state["battlesSinceAd"] = 0
    ad = InterstitialAd(appconfig.INTERSTITIAL_AD_UNIT)
    ad.setAdListener(_ShowWhenLoaded(ad))
    ad.load()


def banner(adFree):
    if adFree or not AdManager.isInitialized() or not AdManager.isSupported(AdFormat.BANNER):
        return None
    b = BannerAd(appconfig.BANNER_AD_UNIT)
    b.load()
    return b


def _standIn(granted):
    d = Dialog("Sponsored", BorderLayout())
    d.setUIID("AdDialog")
    d.add(BorderLayout.CENTER, SpanLabel("An ad would play here. Install an ad network cn1lib to show real ones."))
    d.setTimeout(1500)
    d.show()
    granted()
