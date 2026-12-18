# Python twin of basics-java-016.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::basics-java-016[]
    hi = Form("Border Layout", BorderLayout())
    (hi.add(BorderLayout.CENTER, Label("Center"))
        .add(BorderLayout.SOUTH, Label("South"))
        .add(BorderLayout.NORTH, Label("North"))
        .add(BorderLayout.EAST, Label("East"))
        .add(BorderLayout.WEST, Label("West")))
    hi.show()
    # end::basics-java-016[]
