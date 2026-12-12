# Python twin of basics-java-020.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.table import TableLayout


def snippet():
    # tag::basics-java-020[]
    hi = Form("TableLayout", TableLayout(2, 2))
    hi.add(Label("First"))
    hi.add(Label("Second"))
    hi.add(Label("Third"))
    hi.add(Label("Fourth"))
    hi.add(Label("Fifth"))
    hi.show()
    # end::basics-java-020[]
