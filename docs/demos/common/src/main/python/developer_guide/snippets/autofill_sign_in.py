# Python twin of autofill-sign-in (scripts/developer-guide/guide_languages.rb).
import json

from java.com.codename1.io.rest import Rest
from java.com.codename1.ui import AutofillHint, Button, Display, Form, TextArea, TextField
from java.com.codename1.ui.layouts import BoxLayout


# tag::autofill-sign-in[]
def sign_in_form():
    form = Form("Sign in", BoxLayout.y())
    user = TextField("", "Email")
    user.setConstraint(TextArea.EMAILADDR)
    user.setAutofillHint(AutofillHint.USERNAME)
    password = TextField("", "Password")
    password.setConstraint(TextArea.PASSWORD)
    password.setAutofillHint(AutofillHint.CURRENT_PASSWORD)
    sign_in = Button("Sign in")

    def on_sign_in(evt):
        r = (Rest.post("https://api.example.com/login")
             .jsonContent()
             .body(json.dumps({"user": user.getText(), "password": password.getText()}))
             .getAsJsonMap())
        if r.getResponseCode() == 200:
            # The server accepted the pair: let the password manager save it.
            Display.getInstance().commitAutofill()
            Form("Home", BoxLayout.y()).show()

    sign_in.addActionListener(on_sign_in)
    form.addAll(user, password, sign_in)
    return form
# end::autofill-sign-in[]
