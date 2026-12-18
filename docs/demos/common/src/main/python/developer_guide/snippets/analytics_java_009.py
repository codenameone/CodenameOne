# Python twin of analytics-java-009 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, FirebaseAnalyticsProvider


def snippet():
    # tag::analytics-java-009[]
    Analytics.addProvider(FirebaseAnalyticsProvider())
    # end::analytics-java-009[]
