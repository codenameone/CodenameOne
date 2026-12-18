# Python twin of io-java-126.


def snippet(result):
    # tag::io-java-126[]
    id = result.getAsIntegerArray("//player[@rank]/@id")
    # end::io-java-126[]
