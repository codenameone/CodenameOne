# Python twin of vpn-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import NetworkManager


def snippet():
    # tag::vpn-java-003[]
    if NetworkManager.getInstance().isVPNActive():
        pass  # traffic is being tunnelled by something
    # end::vpn-java-003[]
