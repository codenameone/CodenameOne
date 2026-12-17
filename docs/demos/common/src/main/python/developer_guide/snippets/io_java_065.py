# Python twin of io-java-065.
from java.com.codename1.io import Storage
from java.java.util import HashMap


def snippet():
    # tag::io-java-065[]
    h = HashMap()
    h.put("Hi", "World")
    h.put("data", bytes([1]))
    Storage.getInstance().writeObject("Test", h)
    # end::io-java-065[]
