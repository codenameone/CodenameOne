# Python twin of io-java-124.


def snippet(result):
    # tag::io-java-124[]
    id = result.getAsInteger("//player[lastname='Hewitt']/@id")
    # end::io-java-124[]
