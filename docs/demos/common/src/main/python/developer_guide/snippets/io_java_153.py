# Python twin of io-java-153.
from java.com.codename1.properties import Property


# tag::io-java-153[]
class SubjectProperty(Property):
    def __init__(self, meeting):
        super().__init__("subject", "")
        self.meeting = meeting

    def set(self, value):
        if value is None:
            return self.meeting
        return super().set(value)
# end::io-java-153[]
