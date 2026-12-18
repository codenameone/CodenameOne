# Python twin of network-connectivity-java-011 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io.bonjour import BonjourPublisher


def snippet():
    # tag::network-connectivity-java-011[]
    pub = BonjourPublisher.publish("My Server", "_http._tcp.", 8080, None)

    # later:
    pub.unpublish()
    # end::network-connectivity-java-011[]
