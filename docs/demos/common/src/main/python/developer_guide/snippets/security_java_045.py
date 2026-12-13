# Python twin of security-java-045 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import OtpField
from java.com.codename1.security import Otp


def snippet(form, secret):
    # tag::security-java-045[]
    otp = OtpField(6)                  # 6 digits, numeric

    def onComplete(evt):
        if Otp.verifyTotp(secret, otp.getText(), 1):
            # accepted
            pass
        else:
            otp.clear()

    otp.addCompleteListener(onComplete)
    form.add(otp)
    # end::security-java-045[]
