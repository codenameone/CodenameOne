# Python twin of analytics-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, AnalyticsConsent


def snippet():
    # tag::analytics-java-004[]
    Analytics.setConsent(AnalyticsConsent.builder().all().adStorage(False).build())
    # end::analytics-java-004[]
