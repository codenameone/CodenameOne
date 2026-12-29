# Python twin of hybrid-signature (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import HybridSignature


def snippet(document):
    # tag::hybrid-signature[]
    signer = HybridSignature.generateKeyPair()  # [publicKey, privateKey]
    context = b"invoice v1"

    signature = HybridSignature.sign(signer[1], document, context)
    valid = HybridSignature.verify(document, signature, signer[0], context)
    # end::hybrid-signature[]
