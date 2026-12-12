# Python twin of analytics-java-005 (scripts/developer-guide/python_twins.rb).
from java.com.codename1.analytics import Analytics, ConsentMode


def snippet():
    # tag::analytics-java-005[]
    Analytics.setConsentMode(ConsentMode.OPT_OUT)
    # end::analytics-java-005[]
