# Python twin of io-java-101.
from java.com.codename1.io import ConnectionRequest, Util


def snippet(url, value):
    # tag::io-java-101[]
    request = ConnectionRequest(url +
        "?MyArgName=" + Util.encodeUrl(value), False)
    # end::io-java-101[]
