# Python twin of basics-java-031-reference.
from java.com.codename1.ui import Button, Container, TextField
from java.com.codename1.ui.layouts import LayeredLayout


def snippet():
    cnt = Container(LayeredLayout())
    ll = cnt.getLayout()
    btn = Button("Submit")
    tf = TextField()
    cnt.add(tf).add(btn)
    # tag::basics-java-031-reference[]
    (ll.setInsets(tf, "auto")
        .setInsets(btn, "auto auto auto 0")
        .setReferenceComponentLeft(btn, tf, 1.0))
    # end::basics-java-031-reference[]
