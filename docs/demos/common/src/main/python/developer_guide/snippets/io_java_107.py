# Python twin of io-java-107.
from java.com.codename1.io import NetworkManager


def snippet(request):
    # tag::io-java-107[]
    NetworkManager.getInstance().addErrorListener(lambda e: e.consume())
    NetworkManager.getInstance().addToQueue(request)
    # end::io-java-107[]
