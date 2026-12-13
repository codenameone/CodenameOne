# Python twin of security-java-028 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Otp, SecureRandom


def snippet():
    # tag::security-java-028[]
    # 1. Generate (or fetch from your server) a 20-byte secret -- 160 bits is the
    #    de-facto standard for authenticator compatibility.
    secret = SecureRandom.bytes(20)

    # 2. Build the otpauth URI. The authenticator app stores the secret against
    #    the "Acme Bank: alice@example.com" label and tags it with the issuer
    #    so it can show "Acme Bank" next to the rotating code.
    uri = Otp.otpauthUri("Acme Bank", "alice@example.com", secret)

    # 3. Render `uri` as a QR code and show it on screen for the user to scan.
    #    See "Rendering the QR code" below.
    # end::security-java-028[]
