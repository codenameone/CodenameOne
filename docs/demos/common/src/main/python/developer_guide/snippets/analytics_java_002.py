# Python twin of analytics-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics import Analytics, AnalyticsConsent


def snippet():
    # tag::analytics-java-002[]
    Analytics.setConsent(AnalyticsConsent.builder()
                         .analytics(True)
                         .crashReporting(True)
                         .personalization(False)
                         .build())
    # end::analytics-java-002[]
