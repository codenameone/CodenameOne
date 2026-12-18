# Python twin of analytics-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, AnalyticsConsent


def snippet():
    # tag::analytics-java-003[]
    Analytics.setConsent(AnalyticsConsent.all())
    # end::analytics-java-003[]
