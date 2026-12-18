# Python twin of io-java-075.


def snippet():
    # tag::io-java-075[]
    class Meeting:
        def getWhen(self):
            return self.when

        def getSubject(self):
            return self.subject

        def getAttendance(self):
            return self.attendance

        def setWhen(self, when):
            self.when = when

        def setSubject(self, subject):
            self.subject = subject

        def setAttendance(self, attendance):
            self.attendance = attendance
    # end::io-java-075[]
