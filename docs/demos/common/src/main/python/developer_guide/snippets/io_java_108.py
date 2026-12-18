# Python twin of io-java-108.
from java.com.codename1.io import ConnectionRequest, NetworkManager


# tag::io-java-108[]
class CodeAwareRequest(ConnectionRequest):
    def __init__(self, url):
        super().__init__(url, False)

    def handleErrorResponseCode(self, code, message):
        if code == 444:
            # do something
            return
        super().handleErrorResponseCode(code, message)

    def readResponse(self, input):
        # just read from the response input stream
        pass


def snippet(url="https://example.com/api"):
    request = CodeAwareRequest(url)
    NetworkManager.getInstance().addToQueue(request)
# end::io-java-108[]
