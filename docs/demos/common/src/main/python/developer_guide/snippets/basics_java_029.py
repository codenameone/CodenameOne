# Python twin of basics-java-029.
from java.com.codename1.ui import Button, Container
from java.com.codename1.ui.layouts import LayeredLayout


def snippet():
    cnt = Container(LayeredLayout())
    btn = Button("Submit")
    ll = cnt.getLayout()
    cnt.add(btn)
    # tag::basics-java-029[]
    ll.setInsets(btn, "auto 5mm auto auto")
    # end::basics-java-029[]
