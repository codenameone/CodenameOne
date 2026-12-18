# Python twin of advertising-java-004.
from java.com.codename1.ads import AdListener, InterstitialAd


def snippet(levelComplete):
    # tag::advertising-java-004[]
    ad = InterstitialAd("ca-app-pub-xxx/yyy")

    class _Listener(AdListener):
        # Do not show from onLoaded(): onDismissed() loads the next ad,
        # which would then show itself the moment it arrives, and the user
        # never escapes the sequence.
        def onDismissed(self):
            ad.load()  # preload the next

    ad.setAdListener(_Listener())
    ad.load()

    # Show it where an ad belongs -- a natural break such as the end of a
    # level. Loading is asynchronous, so the readiness check belongs in the
    # handler that runs at the break; straight after load() nothing is ready
    # yet and the ad would never appear.
    def on_level_complete(e):
        if ad.isLoaded():
            ad.show()

    levelComplete.addActionListener(on_level_complete)
    # end::advertising-java-004[]
    return ad
