# Python twin of autofill-sign-up (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import AutofillHint, Form, TextArea, TextField
from java.com.codename1.ui.layouts import BoxLayout


# tag::autofill-sign-up[]
def sign_up_form():
    form = Form("Create account", BoxLayout.y())
    user = TextField("", "Email")
    user.setAutofillHint(AutofillHint.USERNAME)
    password = TextField("", "Password")
    password.setConstraint(TextArea.PASSWORD)
    # Offers a generated strong password where the platform has one.
    password.setAutofillHint(AutofillHint.NEW_PASSWORD)
    postal = TextField("", "Postal code")
    postal.setAutofillHint(AutofillHint.POSTAL_CODE)
    form.addAll(user, password, postal)
    return form
# end::autofill-sign-up[]
