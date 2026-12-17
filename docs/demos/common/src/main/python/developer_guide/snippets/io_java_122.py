# Python twin of io-java-122.


def snippet(result):
    # tag::io-java-122[]
    first2 = result.getAsStringArray("//player[position() < 2]/firstname")

    secondLast = result.getAsString("//player[last() - 1]/firstname")
    # end::io-java-122[]
