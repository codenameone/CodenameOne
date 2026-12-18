# Python twin of io-java-100.
from java.com.codename1.io import ConnectionRequest


def snippet(url, value):
    # tag::io-java-100[]
    request = ConnectionRequest(url, False)
    request.addArgument("MyArgName", value)
    # end::io-java-100[]
