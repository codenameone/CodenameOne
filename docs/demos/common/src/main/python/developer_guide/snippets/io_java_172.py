# Python twin of io-java-172 (scripts/developer-guide/guide_languages.rb).
from java.java.util import Date
from java.com.codename1.properties import IntProperty, Property, PropertyBusinessObject, PropertyIndex, UiBinding
from java.com.codename1.ui import ButtonGroup, Container, Display, RadioButton, TextField
from java.com.codename1.ui.layouts import BoxLayout, GridLayout
from java.com.codename1.ui.spinner import Picker


# The Contact model of io-java-088, repeated so this file stands alone.
class Contact(PropertyBusinessObject):
    def __init__(self):
        self.id = IntProperty("id")
        self.name = Property("name")
        self.email = Property("email")
        self.phone = Property("phone")
        self.dateOfBirth = Property("dateOfBirth", Date)
        self.gender = Property("gender")
        self.rank = IntProperty("rank")
        self.idx = PropertyIndex(self, "Contact", self.id, self.name, self.email,
                                 self.phone, self.dateOfBirth, self.gender, self.rank)

        self.name.setLabel("Name")
        self.email.setLabel("E-Mail")
        self.phone.setLabel("Phone")
        self.dateOfBirth.setLabel("Date Of Birth")
        self.gender.setLabel("Gender")
        self.rank.setLabel("Rank")

    def getPropertyIndex(self):
        return self.idx


def snippet():
    c = Contact()
    # tag::io-java-172[]
    resp = Container(BoxLayout.y())
    uib = UiBinding()

    nameTf = TextField()
    uib.bind(c.name, nameTf)
    resp.add(c.name.getLabel()).add(nameTf)  # <1>

    emailTf = TextField()
    emailTf.setConstraint(TextField.EMAILADDR)
    uib.bind(c.email, emailTf)
    resp.add(c.email.getLabel()).add(emailTf)

    phoneTf = TextField()
    phoneTf.setConstraint(TextField.PHONENUMBER)
    uib.bind(c.phone, phoneTf)
    resp.add(c.phone.getLabel()).add(phoneTf)

    dateOfBirth = Picker()
    dateOfBirth.setType(Display.PICKER_TYPE_DATE)  # <2>
    uib.bind(c.dateOfBirth, dateOfBirth)
    resp.add(c.dateOfBirth.getLabel()).add(dateOfBirth)

    genderGroup = ButtonGroup()
    male = RadioButton.createToggle("Male", genderGroup)
    female = RadioButton.createToggle("Female", genderGroup)
    undefined = RadioButton.createToggle("Undefined", genderGroup)
    # a Python list converts to the Object[] that bindGroup takes
    uib.bindGroup(c.gender, ["M", "F", "U"], male, female, undefined)  # <3>
    resp.add(c.gender.getLabel()).add(GridLayout.encloseIn(3, male, female, undefined))

    rankTf = TextField()
    rankTf.setConstraint(TextField.NUMERIC)
    uib.bind(c.rank, rankTf)  # <4>
    resp.add(c.rank.getLabel()).add(rankTf)
    # end::io-java-172[]
    return resp
