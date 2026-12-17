# Python twin of basics-java-002.
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::basics-java-002[]
    cnt = Container(BoxLayout.y())
    cnt.add(Label("Just Added"))
    # end::basics-java-002[]
