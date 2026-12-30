# Python twin of argon2-derive (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Argon2, SecureRandom


def snippet():
    # tag::argon2-derive[]
    password = b"correct horse battery staple"
    salt = SecureRandom.bytes(16)              # store it beside the result
    key = Argon2.argon2id(password, salt, 2, 19 * 1024, 1, 32)
    # end::argon2-derive[]
