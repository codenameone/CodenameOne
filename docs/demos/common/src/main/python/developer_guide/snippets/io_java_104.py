# Python twin of io-java-104.
from java.com.codename1.util import Base64


def snippet(request, user, password):
    # tag::io-java-104[]
    authCode = user + ":" + password
    authHeader = "Basic " + Base64.encodeNoNewline(authCode.encode())
    request.addRequestHeader("Authorization", authHeader)
    # end::io-java-104[]
