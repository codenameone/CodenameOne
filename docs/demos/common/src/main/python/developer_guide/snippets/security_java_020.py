# Python twin of security-java-020 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import SecureRandom


def snippet():
    # tag::security-java-020[]
    iv  = SecureRandom.bytes(12)      # 12-byte AES-GCM nonce
    pin = SecureRandom.intBelow(1_000_000)   # bias-free 6-digit code
    id  = SecureRandom.longBelow(1 << 53)
    # end::security-java-020[]
