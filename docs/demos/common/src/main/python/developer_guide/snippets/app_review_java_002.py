# Python twin of app-review-java-002.
from java.com.codename1.appreview import AppReview
from java.com.codename1.ui import CN


def snippet(form):
    # tag::app-review-java-002[]
    # When no native review prompt is available the dialog falls back to
    # opening this URL, and that happens on the simulator, the desktop and
    # the web target as well as on a device, so every target needs an answer
    # rather than everything-except-Android getting the Apple listing.
    if CN.getPlatformName() == "ios":
        storeUrl = "https://apps.apple.com/app/id0000000000"
    elif CN.getPlatformName() == "and":
        storeUrl = "https://play.google.com/store/apps/details?id=com.example.app"
    else:
        storeUrl = "https://example.com/app"  # no store listing to send them to

    (AppReview.getInstance()
            .setMinimumLaunches(5)  # at least 5 launches
            .setMinimumDaysInstalled(3)  # and installed at least 3 days
            .setDaysBetweenPrompts(30)  # never nag more than monthly
            .setStoreUrl(storeUrl)
            .setSupportEmail("support@example.com"))

    # registerSession() prompts as soon as the thresholds are met, and the
    # fallback dialog is a Sheet, which throws when no form is current. That
    # is exactly the state during init, so configure there and record the
    # session once a form is up.
    def on_show(evt):
        # Once per launch. registerSession() increments the launch
        # counter, and a show listener fires again every time the user
        # navigates back here -- which would reach the thresholds after
        # a few screens rather than after the launches you configured.
        form.removeShowListener(on_show)
        AppReview.getInstance().registerSession()

    form.addShowListener(on_show)
    # end::app-review-java-002[]
