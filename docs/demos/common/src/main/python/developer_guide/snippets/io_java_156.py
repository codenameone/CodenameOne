# Python twin of io-java-156.


def snippet(jsonParsedData, meet):
    # tag::io-java-156[]
    meet.getPropertyIndex().populateFromMap(jsonParsedData)
    # end::io-java-156[]
