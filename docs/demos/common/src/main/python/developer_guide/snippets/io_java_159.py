# Python twin of io-java-159.
from java.java.util import Date


def snippet(Meeting):
    # tag::io-java-159[]
    meet = Meeting()
    meet.subject.set("My Subject")
    meet.when.set(Date())
    # end::io-java-159[]
