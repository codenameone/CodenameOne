# Python twin of security-java-033 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Secrets


def snippet():
    # tag::security-java-033[]
    # off the EDT -- the first call may hit the network:
    mapsKey = Secrets.get("googlemaps.key")
    # end::security-java-033[]
