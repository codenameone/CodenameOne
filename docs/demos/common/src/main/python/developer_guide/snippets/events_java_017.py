# Python twin of events-java-017.
from java.com.codename1.ui.util import EventDispatcher


def snippet():
    listeners = EventDispatcher()
    # tag::events-java-017[]
    def fireEvent(ev):
        listeners.fireActionEvent(ev)
    # end::events-java-017[]
