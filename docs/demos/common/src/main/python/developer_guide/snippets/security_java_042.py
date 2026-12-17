# Python twin of security-java-042 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Base32, Otp


def snippet(userInput):
    # tag::security-java-042[]
    secret = Base32.decode("JBSWY3DPEHPK3PXP")

    # Generate the current 6-digit TOTP code (30-second step, SHA-1)
    code = Otp.totp(secret)

    # Verify the code the user typed in, allowing one step of clock skew on
    # either side (so the previous, current, and next codes are all accepted)
    ok = Otp.verifyTotp(secret, userInput, 1)
    # end::security-java-042[]
