# Python twin of io-java-097.
from java.com.codename1.io import ConnectionRequest, NetworkManager


def snippet(url):
    # tag::io-java-097[]
    request = ConnectionRequest(url, False)

    def onResponse(e):
        # process the response
        pass

    request.addResponseListener(onResponse)

    # request will be handled asynchronously
    NetworkManager.getInstance().addToQueue(request)
    # end::io-java-097[]
