# Python twin of io-java-120.


def snippet(result):
    # tag::io-java-120[]
    # get all address_component names anywhere in the document with a type "political"
    array = result.getAsStringArray("//address_component[type='political']/long_name")

    # get all types anywhere under the second result (dimension is 0-based)
    types = result.getAsStringArray("/result[1]//type")
    # end::io-java-120[]
