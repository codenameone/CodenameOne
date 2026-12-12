# Python twin of io-java-114.
from java.com.codename1.io import JSONParser


def snippet(reader):
    # tag::io-java-114[]
    parser = JSONParser()
    response = parser.parse(reader)
    # end::io-java-114[]
