# Python twin of io-java-130.
from java.com.codename1.io.rest import Rest


def snippet(myUrl):
    # tag::io-java-130[]
    jsonData = Rest.get(myUrl).getAsJsonMap().getResponseData()
    # end::io-java-130[]
