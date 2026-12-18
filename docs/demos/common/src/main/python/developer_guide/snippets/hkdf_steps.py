# Python twin of hkdf-steps (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Hkdf


def snippet(salt, shared):
    # tag::hkdf-steps[]
    prk = Hkdf.extract("SHA-256", salt, shared)
    sendKey = Hkdf.expand("SHA-256", prk, b"send", 32)
    receiveKey = Hkdf.expand("SHA-256", prk, b"receive", 32)
    # end::hkdf-steps[]
