# Python twin of events-java-011.
from java.com.codename1.ui.util import EventDispatcher


def snippet():
    # tag::events-java-011[]
    class ActionSource:
        def __init__(self):
            self.listeners = EventDispatcher()

        def addActionListener(self, a):
            self.listeners.addListener(a)

        def removeActionListener(self, a):
            self.listeners.removeListener(a)
    # end::events-java-011[]
