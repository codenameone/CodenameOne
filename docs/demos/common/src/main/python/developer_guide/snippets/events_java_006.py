# Python twin of events-java-006.
from java.com.codename1.io import NetworkManager


def snippet():
    # tag::events-java-006[]
    def onNetworkError(ev):
        # now we have access to the methods on NetworkEvent that provide more information about the network specific flags
        pass
    NetworkManager.getInstance().addErrorListener(onNetworkError)
    # end::events-java-006[]
