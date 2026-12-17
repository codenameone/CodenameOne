# Python twin of network-connectivity-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import NetworkManager


def snippet():
    # tag::network-connectivity-java-006[]
    def on_network_type_changed(oldType, newType, vpnActive):
        if newType == NetworkManager.NETWORK_TYPE_NONE:
            pass  # offline -- queue uploads for later
        if vpnActive:
            pass  # refuse to roam to corporate-only resources

    NetworkManager.getInstance().addNetworkTypeListener(on_network_type_changed)
    # end::network-connectivity-java-006[]
