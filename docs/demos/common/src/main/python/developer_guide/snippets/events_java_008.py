# Python twin of events-java-008.
from java.com.codename1.io import ConnectionRequest


def snippet():
    # tag::events-java-008[]
    r = ConnectionRequest()

    def onResponse(e):
        data = e.getMetaData()
        # work with the byte data
    r.addResponseListener(onResponse)
    # end::events-java-008[]
