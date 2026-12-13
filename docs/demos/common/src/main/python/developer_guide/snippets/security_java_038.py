# Python twin of security-java-038 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Cipher, KeyGenerator, SecureRandom


def snippet(plaintext):
    # tag::security-java-038[]
    key   = KeyGenerator.aes(256)
    nonce = SecureRandom.bytes(12)
    aad   = b"v1"

    ciphertext = Cipher.aesEncrypt(Cipher.AES_GCM, key, nonce, aad, plaintext)
    decrypted  = Cipher.aesDecrypt(Cipher.AES_GCM, key, nonce, aad, ciphertext)
    # end::security-java-038[]
