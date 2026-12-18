# Python twin of advertising-java-006.
from java.com.codename1.ads import AdError, AdListener, RewardedAd, ServerSideVerificationOptions
from java.com.codename1.ui.util import UITimer
from java.java.lang import Math


def snippet(userId, watchForCoins, form, showRewardPending):
    # tag::advertising-java-006[]
    ad = RewardedAd("ca-app-pub-xxx/yyy")
    ad.setServerSideVerificationOptions(ServerSideVerificationOptions(userId, "level=7"))
    # show() does nothing when no ad is loaded, so the offer starts disabled
    # and goes back to disabled the moment it is spent.
    watchForCoins.setEnabled(False)

    def on_watch(e):
        watchForCoins.setEnabled(False)

        def on_reward(reward):
            # Server-side verification is configured above, so the network
            # posts the reward to your server and that is what credits the
            # user. This callback runs before anything has verified it, so
            # it is presentation only -- crediting here would pay twice.
            showRewardPending(reward.getAmount())

        ad.show(on_reward)

    watchForCoins.addActionListener(on_watch)

    class _Listener(AdListener):
        def __init__(self):
            super().__init__()
            self.retryDelay = 1000
            self.loadFailures = 0

        def onLoaded(self):
            self.retryDelay = 1000
            self.loadFailures = 0
            # A rewarded ad is an opt-in format, so a loaded ad only enables
            # the offer. Showing it here would put a full screen ad in front
            # of a user who never asked for one.
            watchForCoins.setEnabled(True)

        def onDismissed(self):
            # A shown ad is spent and a session cannot be shown twice, so
            # load the next one. Without this the offer is enabled once and
            # never again.
            ad.load()

        def onShowFailed(self, error):
            # Nothing was consumed, so put the offer back rather than
            # leaving it disabled for the rest of the screen.
            ad.load()

        def onFailedToLoad(self, error):
            # getCode() is provider specific and getDomain() says whose it
            # is: Codename One's own errors carry no domain, an adapter's
            # carry the SDK's. The numbers collide -- AppLovin reports -1
            # for an unspecified error and CODE_UNSUPPORTED is also -1 --
            # so read the constants only for a framework error. Those two
            # are genuinely permanent: an unsupported platform or a bad ad
            # unit id never becomes valid, and retrying them turns the
            # graceful no-ads path into a permanent timer.
            if error.getDomain() is None and (
                    error.getCode() == AdError.CODE_UNSUPPORTED
                    or error.getCode() == AdError.CODE_INVALID_REQUEST):
                return
            # A provider's code means nothing here, so treat it as possibly
            # transient -- bounded, so an unrecognized permanent failure
            # cannot retry for the life of the screen either.
            self.loadFailures += 1
            if self.loadFailures > 5:
                return
            self.retryDelay = Math.min(self.retryDelay * 2, 60000)
            UITimer.timer(self.retryDelay, False, form, lambda: ad.load())

    ad.setAdListener(_Listener())
    ad.load()
    # end::advertising-java-006[]
    return ad
