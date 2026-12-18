# Python twin of io-java-102.
from java.com.codename1.io import ConnectionRequest


def snippet(url):
    # tag::io-java-102[]
    request = ConnectionRequest(url, False)
    request.setHttpMethod("HEAD")
    # end::io-java-102[]
