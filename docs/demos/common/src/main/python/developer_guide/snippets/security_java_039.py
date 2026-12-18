# Python twin of security-java-039 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Cipher, KeyGenerator, Signature


def snippet(data, payload):
    # tag::security-java-039[]
    # Generate a fresh RSA-2048 key pair (run on a background thread; key
    # generation can take a noticeable amount of time)
    kp = KeyGenerator.rsa(2048)

    # Encrypt a small payload (e.g. wrap an AES key)
    sealed = Cipher.rsaEncrypt(Cipher.RSA_OAEP_SHA256, kp.getPublicKey(), payload)
    opened = Cipher.rsaDecrypt(Cipher.RSA_OAEP_SHA256, kp.getPrivateKey(), sealed)

    # Sign / verify
    sig = Signature.sign(Signature.SHA256_WITH_RSA, kp.getPrivateKey(), data)
    ok = Signature.verify(Signature.SHA256_WITH_RSA, kp.getPublicKey(), data, sig)
    # end::security-java-039[]
