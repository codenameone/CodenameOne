# Python twin of io-java-109.
from java.com.codename1.io import ConnectionRequest, NetworkManager


def snippet(url):
    # tag::io-java-109[]
    request = ConnectionRequest(url, False)
    request.setFailSilently(True)
    NetworkManager.getInstance().addToQueueAndWait(request)
    if request.getResponseCode() < 200 or request.getResponseCode() > 299:
        # probably an error...
        pass
    # end::io-java-109[]
