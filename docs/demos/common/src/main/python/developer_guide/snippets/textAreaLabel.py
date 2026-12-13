# Python twin of textAreaLabel (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import TextArea


def snippet():
    # tag::textAreaLabel[]
    t = TextArea()  # ...
    t.setUIID("Label")
    t.setEditable(False)
    # end::textAreaLabel[]
