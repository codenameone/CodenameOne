# Python twin of textAreaLabel (scripts/developer-guide/python_twins.rb).
from java.com.codename1.ui import TextArea


def snippet():
    # tag::textAreaLabel[]
    t = TextArea()  # ...
    t.setUIID("Label")
    t.setEditable(False)
    # end::textAreaLabel[]
