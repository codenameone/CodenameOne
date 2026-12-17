# Python twin of io-java-154.
from java.com.codename1.io import Log


def snippet(meet):
    # tag::io-java-154[]
    meet.subject.addChangeListener(lambda p: Log.p("New property value is: " + meet.subject.get()))
    # end::io-java-154[]
