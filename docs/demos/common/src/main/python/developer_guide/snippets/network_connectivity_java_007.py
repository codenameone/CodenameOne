# Python twin of network-connectivity-java-007 (scripts/developer-guide/python_twins.rb).
from java.com.codename1.io import NetworkManager


def snippet():
    # tag::network-connectivity-java-007[]
    type_ = NetworkManager.getInstance().getCurrentNetworkType()
    vpn = NetworkManager.getInstance().isVPNActive()
    # end::network-connectivity-java-007[]
