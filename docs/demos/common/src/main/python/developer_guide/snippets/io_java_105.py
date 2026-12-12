# Python twin of io-java-105.
from java.com.codename1.io import NetworkManager
from java.com.codename1.util import Base64


def snippet(user, password):
    # tag::io-java-105[]
    authCode = user + ":" + password
    authHeader = "Basic " + Base64.encodeNoNewline(authCode.encode())
    NetworkManager.getInstance().addDefaultHeader("Authorization", authHeader)
    # end::io-java-105[]
