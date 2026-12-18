# Python twin of io-java-121.


def snippet(result):
    # tag::io-java-121[]
    top2 = result.getAsIntegerArray("//player[@rank < 3]/@id")
    # end::io-java-121[]
