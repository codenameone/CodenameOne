# Python twin of basics-java-027-insets.
from java.com.codename1.ui import Button, Container
from java.com.codename1.ui.layouts import LayeredLayout


def snippet():
    cnt = Container(LayeredLayout())
    btn = Button("Submit")
    ll = cnt.getLayout()
    cnt.add(btn)
    # tag::basics-java-027-insets[]
    ll.setInsets(btn, "auto 0 0 auto")
    # end::basics-java-027-insets[]
