# Python twin of analytics-java-008 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, MatomoAnalyticsProvider


def snippet():
    # tag::analytics-java-008[]
    Analytics.addProvider(MatomoAnalyticsProvider("https://matomo.example.com", 1))
    # end::analytics-java-008[]
