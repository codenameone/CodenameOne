# Python twin of ecdh-derive (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Cipher, Hkdf, KeyAgreement, SecretKey, SecureRandom


def snippet(mine, theirs, message):
    # tag::ecdh-derive[]
    shared = KeyAgreement.ecdh(mine.getPrivateKey(), theirs.getPublicKey())

    # The shared secret is not a key yet. HKDF turns it into one, and the info
    # label keeps keys derived for different purposes apart.
    info = b"chat message key v1"
    key = Hkdf.derive("SHA-256", None, shared, info, 32)

    nonce = SecureRandom.bytes(12)
    sealed = Cipher.aesEncrypt(Cipher.AES_GCM, SecretKey("AES", key),
            nonce, None, message)
    # end::ecdh-derive[]
