# Python twin of io-java-128.


def snippet(request, url, theImageIsHereDoSomethingWithIt):
    # tag::io-java-128[]
    request.setUrl(url)
    request.downloadImageToStorage("cached-image", lambda img: theImageIsHereDoSomethingWithIt(img))
    # end::io-java-128[]
