# Python twin of basics-java-010.
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::basics-java-010[]
    cnt = Container(BoxLayout.y())
    cnt.add(Label("Just Added"))  # <1>
    cnt.addAll(Label("Adding Multiple"),  # <2>
               Label("Second One"))

    (cnt.add(Label("Chaining"))  # <3>
        .add(Label("Value")))
    # end::basics-java-010[]
