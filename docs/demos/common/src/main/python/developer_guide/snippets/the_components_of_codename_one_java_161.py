# Python twin of the-components-of-codename-one-java-161.
from java.com.codename1.ui import Button, Form, TextField
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.validation import LengthConstraint, RegexConstraint, Validator


def automoveToNext(current, next):
    # the masking helper from the previous sample, carried here so this listing runs
    def onDataChanged(type, index):
        val = current.getText()
        if len(val) > 4:
            current.stopEditing()
            current.setText(val[:4])
            rest = val[4:]
            next.setText(rest)
            if len(rest) <= 4:
                next.startEditingAsync()

    current.addDataChangedListener(onDataChanged)


def snippet():
    # tag::the-components-of-codename-one-java-161[]
    firstName = TextField("", "First Name")
    surname = TextField("", "Surname")
    url = TextField("", "URL", 20, TextField.URL)
    email = TextField("", "E-Mail", 20, TextField.EMAILADDR)
    phone = TextField("", "Phone", 20, TextField.PHONENUMBER)
    phoneRegex = "[0-9\\-\\+ ]+"
    num1 = TextField("", "", 5, TextField.NUMERIC)
    num2 = TextField("", "", 5, TextField.NUMERIC)
    num3 = TextField("", "", 5, TextField.NUMERIC)
    num4 = TextField("", "", 5, TextField.NUMERIC)
    submit = Button("Submit")

    # the masking from the previous sample still applies to these fields
    automoveToNext(num1, num2)
    automoveToNext(num2, num3)
    automoveToNext(num3, num4)
    num4.setMaxSize(4)

    v = Validator()
    (v.addConstraint(firstName, LengthConstraint(2))
     .addConstraint(surname, LengthConstraint(2))
     .addConstraint(url, RegexConstraint.validURL())
     .addConstraint(email, RegexConstraint.validEmail())
     .addConstraint(phone, RegexConstraint(phoneRegex, "Must be valid phone number"))
     .addConstraint(num1, LengthConstraint(4))
     .addConstraint(num2, LengthConstraint(4))
     .addConstraint(num3, LengthConstraint(4))
     .addConstraint(num4, LengthConstraint(4)))

    v.addSubmitButtons(submit)

    hi = Form("Validation", BoxLayout(BoxLayout.Y_AXIS))
    (hi.add(firstName).add(surname).add(url).add(email).add(phone)
     .add(num1).add(num2).add(num3).add(num4).add(submit))
    hi.show()
    # end::the-components-of-codename-one-java-161[]
