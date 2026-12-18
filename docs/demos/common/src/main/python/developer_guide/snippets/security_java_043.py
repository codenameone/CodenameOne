# Python twin of security-java-043 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Otp


def snippet(secret, counter, serverAccepted):
    # tag::security-java-043[]
    code = Otp.hotp(secret, counter, 6)
    # advance only once the verifier has accepted it, or a lost code
    # desynchronizes this client from a verifier with no look-ahead window
    if serverAccepted(code):
        counter += 1
    # end::security-java-043[]
