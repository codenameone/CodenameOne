# Python twin of advertising-java-009.
from java.com.codename1.ads import AdConfig, AdConsent, AdManager


def snippet(showAdFreeUi, loadAds):
    # tag::advertising-java-009[]
    cfg = (AdConfig()
            .testMode(True)
            .addTestDevice("YOUR_TEST_DEVICE_ID")
            .tagForChildDirectedTreatment(AdConfig.TAG_FALSE)
            .maxAdContentRating(AdConfig.RATING_G))

    def on_initialized(ready):
        # false when no provider was installed. It is not a report that
        # the network is up: every provider hands its config to the native
        # bridge and answers true straight away, while the SDK behind it
        # initializes asynchronously. Worth checking anyway, because with
        # no provider at all AdConsent reports consent as not required and
        # canRequestAds() answers true, so carrying on would walk into
        # loadAds() with nothing behind it.
        if not ready:
            showAdFreeUi()
            return

        # Consent has to be settled before the first load, not before
        # initialize: requestConsent presents the GDPR form and, on iOS,
        # the App Tracking Transparency prompt, and both need the SDK up.
        def on_consent(status):
            if AdConsent.canRequestAds():
                loadAds()
            else:
                # STATUS_REQUIRED with consent withheld. Personalized ads
                # are off the table; show the app without them rather
                # than blocking on a prompt the user already declined.
                showAdFreeUi()

        AdConsent.requestConsent(on_consent)

    AdManager.initialize(cfg, on_initialized)
    # end::advertising-java-009[]
