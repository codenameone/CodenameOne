# Python twin of io-java-106 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import ConnectionRequest, NetworkManager


def snippet(url="https://example.com/api"):
    # tag::io-java-106[]
    class _Request(ConnectionRequest):
        def readHeaders(self, connection):
            headerNames = self.getHeaderFieldNames(connection)
            for headerName in headerNames:
                headerValue = self.getHeader(connection, headerName)
                # ....

        def readResponse(self, input):
            # just read from the response input stream
            pass

    request = _Request(url, False)
    NetworkManager.getInstance().addToQueue(request)
    # end::io-java-106[]
