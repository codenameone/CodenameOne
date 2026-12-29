# Python twin of argon2-derive (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Argon2, SecureRandom


def snippet(passwordBytes):
    # tag::argon2-derive[]
    salt = SecureRandom.bytes(16)              # store it beside the result
    key = Argon2.argon2id(passwordBytes, salt, 2, 19 * 1024, 1, 32)
    # end::argon2-derive[]
