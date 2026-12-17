# Python twin of phone-number-verification-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import PhoneVerification


def snippet(form, myServerSendsCode, myServerChecksCode, onVerified):
    # tag::phone-number-verification-java-001[]
    verify = PhoneVerification()
    verify.setCodeSender(lambda number, response: myServerSendsCode(number, response))
    verify.setCodeVerifier(lambda number, code, response: myServerChecksCode(number, code, response))
    verify.addVerifiedListener(lambda e: onVerified(verify.getPhoneNumber()))
    form.add(verify)
    # end::phone-number-verification-java-001[]
