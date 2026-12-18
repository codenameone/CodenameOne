# Python twin of io-java-123.


def snippet(result):
    # tag::io-java-123[]
    id = result.getAsInteger("//lastname[text()='Hewitt']/../@id")
    # end::io-java-123[]
