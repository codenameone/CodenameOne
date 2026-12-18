# Python twin of io-java-132.
from java.com.codename1.io.rest import Rest


def snippet(myUrl, bodyValueAsString):
    # tag::io-java-132[]
    jsonData = Rest.post(myUrl).body(bodyValueAsString).getAsJsonMap().getResponseData()
    # end::io-java-132[]
