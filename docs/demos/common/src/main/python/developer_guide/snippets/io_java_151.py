# Python twin of io-java-151. Meeting is the PropertyBusinessObject the
# snippet's context declares; the twin receives its class as a parameter.
from java.com.codename1.io import Log


def snippet(Meeting):
    # tag::io-java-151[]
    meet = Meeting()
    meet.subject.set("My Subject")
    Log.p(meet.subject.get())
    # end::io-java-151[]
