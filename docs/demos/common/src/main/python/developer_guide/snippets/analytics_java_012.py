# Python twin of analytics-java-012 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics.invite import Invites


def snippet():
    # tag::analytics-java-012[]
    # Once the invited user reaches whatever the invite existed for.
    Invites.conversion("signup")
    Invites.conversion("subscribed", 9.99, "USD")
    # end::analytics-java-012[]
