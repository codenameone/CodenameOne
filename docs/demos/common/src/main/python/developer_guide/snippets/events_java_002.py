# Python twin of events-java-002.
from java.com.codename1.ui import Button


def snippet():
    # tag::events-java-002[]
    b = Button("Click Me")

    def clicked(ev):
        # button was clicked, you can do anything you want here.
        pass
    b.addActionListener(clicked)
    # end::events-java-002[]
