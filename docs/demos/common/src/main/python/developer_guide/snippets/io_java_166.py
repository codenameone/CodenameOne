# Python twin of io-java-166.


def snippet(sm, c):
    # tag::io-java-166[]
    contacts = sm.select(c, c.name, True, 1000, 0)

    for cc in contacts:
        currentContact = cc

        # ...
    # end::io-java-166[]
