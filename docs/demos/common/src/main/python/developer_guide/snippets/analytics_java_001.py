# Python twin of analytics-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, AnalyticsEvent


def snippet(throwable):
    # tag::analytics-java-001[]
    Analytics.screen("Home", None)

    # Pick a name of your own. Do not send "purchase" yourself: Purchase
    # emits that one for every completed receipt, so a manual copy counts
    # the same transaction twice and skews the funnel. The automatic events
    # are listed further down this chapter.
    Analytics.event(AnalyticsEvent.create("tutorial_complete")
                    .category("onboarding")
                    .param("step", "checkout")
                    .param("seconds", 42)
                    .build())

    Analytics.setUserProperty("plan", "pro")
    Analytics.crash(throwable, "checkout failed", False)
    # end::analytics-java-001[]
