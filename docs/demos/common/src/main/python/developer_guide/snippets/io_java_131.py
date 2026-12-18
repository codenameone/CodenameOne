# Python twin of io-java-131.
from java.com.codename1.io.rest import Rest


def snippet(myUrl):
    # tag::io-java-131[]
    jsonData = Rest.get(myUrl).acceptJson().getAsJsonMap().getResponseData()
    # end::io-java-131[]
