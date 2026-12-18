# Python twin of basics-java-015.
from java.com.codename1.ui import Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::basics-java-015[]
    box = BoxLayout.encloseX(Label("First"),
                             Label("Second"),
                             Label("Third"),
                             Label("Fourth"),
                             Label("Fifth"))
    # end::basics-java-015[]
