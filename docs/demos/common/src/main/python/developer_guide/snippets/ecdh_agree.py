# Python twin of ecdh-agree (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import KeyAgreement, KeyGenerator


def snippet():
    # tag::ecdh-agree[]
    alice = KeyGenerator.ec(256)
    bob = KeyGenerator.ec(256)

    # Each side combines its own private key with the other's public key.
    atAlice = KeyAgreement.ecdh(alice.getPrivateKey(), bob.getPublicKey())
    atBob = KeyAgreement.ecdh(bob.getPrivateKey(), alice.getPublicKey())
    # atAlice and atBob hold the same 32 bytes
    # end::ecdh-agree[]
