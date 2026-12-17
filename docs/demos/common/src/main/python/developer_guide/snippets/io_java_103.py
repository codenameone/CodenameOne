# Python twin of io-java-103.
from java.com.codename1.io import ConnectionRequest


def snippet(url):
    # tag::io-java-103[]
    request = ConnectionRequest(url, True)
    request.setContentType("text/xml")
    # end::io-java-103[]
