# Python twin of basics-java-019.
from java.com.codename1.ui import Label
from java.com.codename1.ui.layouts import GridLayout


def snippet():
    # tag::basics-java-019[]
    GridLayout.encloseIn(Label("First"),
                         Label("Second"),
                         Label("Third"),
                         Label("Fourth"),
                         Label("Fifth"))
    # end::basics-java-019[]
