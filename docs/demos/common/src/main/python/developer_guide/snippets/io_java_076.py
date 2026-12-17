# Python twin of io-java-076.
from java.com.codename1.properties import Property, PropertyBusinessObject, PropertyIndex


# tag::io-java-076[]
class Meeting(PropertyBusinessObject):
    def __init__(self):
        self.when = Property("when")
        self.subject = Property("subject")
        self.attendance = Property("attendance")
        self.idx = PropertyIndex(self, "Meeting", self.when, self.subject, self.attendance)

    def getPropertyIndex(self):
        return self.idx
# end::io-java-076[]
