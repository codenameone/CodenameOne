# Python twin of phone-number-verification-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import OtpField


def snippet(form, checkCode):
    # tag::phone-number-verification-java-003[]
    otp = OtpField(6)
    otp.addCompleteListener(lambda e: checkCode(otp.getText()))
    form.add(otp)
    otp.startEditing()
    # end::phone-number-verification-java-003[]
