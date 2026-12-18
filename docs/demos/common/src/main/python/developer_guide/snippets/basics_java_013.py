# Python twin of basics-java-013.
from java.com.codename1.ui import Label
from java.com.codename1.ui.layouts import FlowLayout


def snippet():
    # tag::basics-java-013[]
    flowLayout = FlowLayout.encloseIn(
        Label("First"),
        Label("Second"),
        Label("Third"),
        Label("Fourth"),
        Label("Fifth"))
    # end::basics-java-013[]
