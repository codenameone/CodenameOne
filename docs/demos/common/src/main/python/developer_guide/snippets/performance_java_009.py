# Python twin of performance-java-009.
from java.com.codename1.share import SMSShare
from java.com.codename1.ui import Image
from java.com.codename1.ui.util import Resources


# tag::performance-java-009[]
class LazySMSShare(SMSShare):
    def getIcon(self):
        i = super().getIcon()
        if i is None:
            i = Resources.getSystemResource().getImage("sms.png")
            self.setIcon(i)
        return i
# end::performance-java-009[]
