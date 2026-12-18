# Python twin of io-java-127.


def snippet(result):
    # tag::io-java-127[]
    id = result.getAsIntegerArray("//player[@rank=null]/@id")
    # end::io-java-127[]
