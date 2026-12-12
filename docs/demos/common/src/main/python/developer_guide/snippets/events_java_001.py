# Python twin of events-java-001.
from java.com.codename1.ui import Button


def snippet():
    # tag::events-java-001[]
    b = Button("Click Me")

    def actionPerformed(ev):
        # button was clicked, you can do anything you want here
        pass
    b.addActionListener(actionPerformed)
    # end::events-java-001[]
