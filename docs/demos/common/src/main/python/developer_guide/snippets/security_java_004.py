# Python twin of security-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import Util
from java.com.codename1.ui import Form, TextArea, TextField
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::security-java-004[]
    hi = Form("Encoder", BoxLayout.y())
    bla = TextField("", "Type Text Here", 20, TextArea.ANY)
    encoded = TextArea()
    decoded = SpanLabel()
    hi.addAll(bla, encoded, decoded)

    def onChange(a, b):
        s = bla.getText()
        e = Util.xorEncode(s)
        encoded.setText(e)
        decoded.setText(Util.xorDecode(e))
        hi.getContentPane().animateLayout(100)

    bla.addDataChangedListener(onChange)

    hi.show()
    # end::security-java-004[]
