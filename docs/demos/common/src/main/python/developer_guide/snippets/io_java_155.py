# Python twin of io-java-155.
from java.com.codename1.properties import Property, PropertyBusinessObject, PropertyIndex


# tag::io-java-155[]
class Meeting(PropertyBusinessObject):
    def __init__(self):
        self.when = Property("when")
        self.subject = Property("subject")
        self.attendance = Property("attendance")
        self.idx = PropertyIndex(self, "Meeting", self.when, self.subject, self.attendance)

    def getPropertyIndex(self):
        return self.idx

    def toString(self):
        return self.idx.toString()

    def equals(self, obj):
        return obj is not None and isinstance(obj, Meeting) and self.idx.equals(obj.getPropertyIndex())

    def hashCode(self):
        return self.idx.hashCode()
# end::io-java-155[]
