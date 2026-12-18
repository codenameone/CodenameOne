# Python twin of basics-java-028.
from java.com.codename1.ui import Button, Container
from java.com.codename1.ui.layouts import LayeredLayout


def snippet():
    cnt = Container(LayeredLayout())
    btn = Button("Submit")
    ll = cnt.getLayout()
    cnt.add(btn)
    # tag::basics-java-028[]
    ll.setInsets(btn, "auto auto auto 5mm")
    # end::basics-java-028[]
