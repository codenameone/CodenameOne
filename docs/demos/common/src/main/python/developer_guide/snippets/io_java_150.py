# Python twin of io-java-150.
from java.com.codename1.io import Log


class Meeting:
    def getSubject(self):
        return self.subject

    def setSubject(self, subject):
        self.subject = subject


def snippet():
    # tag::io-java-150[]
    meet = Meeting()
    meet.setSubject("My Subject")
    Log.p(meet.getSubject())
    # end::io-java-150[]
