# Python twin of basics-java-027.
from java.com.codename1.ui import Button, Container
from java.com.codename1.ui.layouts import LayeredLayout


def snippet():
    # tag::basics-java-027[]
    cnt = Container(LayeredLayout())
    btn = Button("Submit")
    ll = cnt.getLayout()
    cnt.add(btn)
    ll.setInsets(btn, "auto 0 0 auto")
    # end::basics-java-027[]
