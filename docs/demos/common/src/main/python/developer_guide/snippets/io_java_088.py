# Python twin of io-java-088 (scripts/developer-guide/guide_languages.rb).
from java.java.util import Date
from java.com.codename1.properties import IntProperty, Property, PropertyBusinessObject, PropertyIndex


# tag::io-java-088[]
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
# end::io-java-088[]
