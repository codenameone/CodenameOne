# Python twin of events-java-007.
from java.com.codename1.io import ConnectionRequest


def snippet():
    # tag::events-java-007[]
    class ReadingRequest(ConnectionRequest):
        def __init__(self):
            super().__init__()

        def readResponse(self, input):
            # read the input stream
            pass

    r = ReadingRequest()
    # end::events-java-007[]
    return r
