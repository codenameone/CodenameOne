# Python twin of basics-java-017.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::basics-java-017[]
    hi = Form("Border Layout", BorderLayout())
    hi.getLayout().setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_CENTER)
    (hi.add(BorderLayout.CENTER, Label("Center"))
        .add(BorderLayout.SOUTH, Label("South"))
        .add(BorderLayout.NORTH, Label("North"))
        .add(BorderLayout.EAST, Label("East"))
        .add(BorderLayout.WEST, Label("West")))
    hi.show()
    # end::basics-java-017[]
