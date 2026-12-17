# Python twin of basics-java-021.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import TableLayout


def snippet():
    # tag::basics-java-021[]
    table = TableLayout.encloseIn(2,
                                  Label("First"),
                                  Label("Second"),
                                  Label("Third"),
                                  Label("Fourth"),
                                  Label("Fifth"))
    hi = Form("TableLayout Enclose 2", BorderLayout())
    hi.add(BorderLayout.CENTER, table)
    hi.show()
    # end::basics-java-021[]
