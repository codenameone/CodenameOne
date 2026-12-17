# Python twin of basics-java-014.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::basics-java-014[]
    hi = Form("Box Y Layout", BoxLayout(BoxLayout.Y_AXIS))
    (hi.add(Label("First"))
        .add(Label("Second"))
        .add(Label("Third"))
        .add(Label("Fourth"))
        .add(Label("Fifth")))
    # end::basics-java-014[]
