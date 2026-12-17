# Python twin of io-java-111.
from java.com.codename1.io import MultipartRequest, NetworkManager


def snippet(url, fullPathToFile):
    # tag::io-java-111[]
    request = MultipartRequest()
    request.setUrl(url)
    request.addData("myFileName", fullPathToFile, "text/plain")
    NetworkManager.getInstance().addToQueue(request)
    # end::io-java-111[]
