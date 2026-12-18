# Python twin of io-java-015.
from java.com.codename1.io import NetworkManager


def snippet():
    # tag::io-java-015[]
    NetworkManager.getInstance().updateThreadCount(4)
    # end::io-java-015[]
