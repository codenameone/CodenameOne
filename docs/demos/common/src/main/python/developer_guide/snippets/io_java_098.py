# Python twin of io-java-098.
from java.com.codename1.io import ConnectionRequest, NetworkManager


# tag::io-java-098[]
class PostRequest(ConnectionRequest):
    def __init__(self, url):
        super().__init__(url, False)

    def readResponse(self, input):
        # just read from the response input stream
        pass

    def postResponse(self):
        # invoked on the EDT after processing is complete to allow the networking code
        # to update the UI
        pass

    def buildRequestBody(self, os):
        # writes post data, by default this "just works" but if you want to write this
        # manually then override this
        pass


def snippet(url="https://example.com/api"):
    request = PostRequest(url)
    NetworkManager.getInstance().addToQueue(request)
# end::io-java-098[]
