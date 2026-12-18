# Python twin of io-java-117.
from java.com.codename1.xml import XMLParser


def snippet(reader):
    # tag::io-java-117[]
    parser = XMLParser()
    elem = parser.parse(reader)
    # end::io-java-117[]
