# Python twin of io-java-016.
from java.com.codename1.io import NetworkManager


def snippet():
    # tag::io-java-016[]
    nm = NetworkManager.getInstance()
    if nm.isVPNDetectionSupported():
        vpnActive = nm.isVPNActive()
    # end::io-java-016[]
