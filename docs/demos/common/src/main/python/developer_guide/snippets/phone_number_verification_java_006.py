# Python twin of phone-number-verification-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import PhoneVerification


def snippet(myOwnVerifyButton, myOwnEditNumberButton, myServerChecksCode):
    # tag::phone-number-verification-java-006[]
    verify = PhoneVerification()
    verify.setCodeVerifier(lambda number, code, response: myServerChecksCode(number, code, response))

    # we sent the message ourselves, so start at the code
    verify.showCodeStage("+972501234567")

    # ... and drive the rest from our own controls
    myOwnVerifyButton.addActionListener(lambda e: verify.submitCode())
    myOwnEditNumberButton.addActionListener(lambda e: verify.showNumberStage())
    # end::phone-number-verification-java-006[]
