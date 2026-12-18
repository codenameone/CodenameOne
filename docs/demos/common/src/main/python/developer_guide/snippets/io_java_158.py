# Python twin of io-java-158.
from java.java.util import Date


def snippet(Meeting):
    # tag::io-java-158[]
    meet = Meeting() \
        .subject.set("My Subject") \
        .when.set(Date())
    # end::io-java-158[]
