# Python twin of security-java-044 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import OtpField
from java.com.codename1.security import Otp
from java.com.codename1.ui import Dialog


def snippet(form, secret, grantAccess):
    # tag::security-java-044[]
    field = OtpField(6)

    def onComplete(evt):
        userInput = field.getText()
        # tolerance=1 allows the previous, current, and next 30-second
        # windows to compensate for clock skew between the device and the
        # server. tolerance=0 is strict but unforgiving; tolerance=2 or 3
        # is more permissive but increases the brute-force attack surface.
        if Otp.verifyTotp(secret, userInput, 1):
            # Where this check runs on your server, record the time
            # step this code belongs to and reject a second code from
            # the same step: verifyTotp is stateless, so a captured
            # code stays valid for the rest of the tolerance window.
            grantAccess()
        else:
            field.clear()
            Dialog.show("Invalid code", "Try again", "OK", None)

    field.addCompleteListener(onComplete)
    form.add(field)
    # end::security-java-044[]
