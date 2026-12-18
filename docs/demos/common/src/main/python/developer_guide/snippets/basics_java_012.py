# Python twin of basics-java-012.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import FlowLayout


def snippet():
    # tag::basics-java-012[]
    hi = Form("Flow Layout", FlowLayout())
    (hi.add(Label("First"))
        .add(Label("Second"))
        .add(Label("Third"))
        .add(Label("Fourth"))
        .add(Label("Fifth")))
    hi.show()
    # end::basics-java-012[]
