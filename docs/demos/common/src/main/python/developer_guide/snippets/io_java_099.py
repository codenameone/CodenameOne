# Python twin of io-java-099.
from java.com.codename1.io import ConnectionRequest, NetworkManager


def snippet(url):
    # tag::io-java-099[]
    request = ConnectionRequest(url, False)
    # request will be handled synchronously
    NetworkManager.getInstance().addToQueueAndWait(request)
    resultOfRequest = request.getResponseData()
    # end::io-java-099[]
