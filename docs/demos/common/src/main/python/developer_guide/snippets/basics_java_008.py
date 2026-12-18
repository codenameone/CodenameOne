# Python twin of basics-java-008.
from java.com.codename1.io import NetworkManager


def snippet(myConnectionRequest):
    # tag::basics-java-008[]
    NetworkManager.getInstance().addToQueue(myConnectionRequest)
    # end::basics-java-008[]
