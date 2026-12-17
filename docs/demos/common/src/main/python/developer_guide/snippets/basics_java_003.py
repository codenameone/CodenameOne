# Python twin of basics-java-003.
from java.com.codename1.ui import Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet(cnt):
    # tag::basics-java-003[]
    cnt.add(BorderLayout.NORTH, Label("Just Added"))
    # end::basics-java-003[]
