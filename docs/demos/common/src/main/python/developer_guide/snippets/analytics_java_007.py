# Python twin of analytics-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, GoogleAnalyticsProvider


def snippet():
    # tag::analytics-java-007[]
    Analytics.addProvider(GoogleAnalyticsProvider("G-XXXXXXXX", "API_SECRET"))
    # end::analytics-java-007[]
