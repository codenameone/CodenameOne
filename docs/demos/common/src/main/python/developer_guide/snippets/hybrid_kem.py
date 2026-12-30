# Python twin of hybrid-kem (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import HybridKem


def snippet():
    # tag::hybrid-kem[]
    recipient = HybridKem.generateKeyPair()    # [publicKey, privateKey]

    # The sender needs only the public key, and sends the second value.
    sealed = HybridKem.encapsulate(recipient[0])
    senderKey = sealed[0]
    ciphertext = sealed[1]

    recipientKey = HybridKem.decapsulate(recipient[1], ciphertext)
    # senderKey and recipientKey hold the same 32 bytes
    # end::hybrid-kem[]
