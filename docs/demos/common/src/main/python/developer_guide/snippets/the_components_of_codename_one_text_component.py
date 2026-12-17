# Python twin of the-components-of-codename-one-text-component.
from java.com.codename1.ui import Form, TextArea, TextField
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-text-component[]
    hi = Form("Text", BoxLayout.y())
    plain = TextField("", "Any text")
    email = TextField("", "E-Mail", 20, TextField.EMAILADDR)
    url = TextField("", "URL", 20, TextField.URL)
    phone = TextField("", "Phone", 20, TextField.PHONENUMBER)
    number = TextField("", "Number", 20, TextField.NUMERIC)
    notes = TextArea(4, 20)
    notes.setHint("Notes")
    hi.addAll(plain, email, url, phone, number, notes)
    hi.show()
    # end::the-components-of-codename-one-text-component[]
