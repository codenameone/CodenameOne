# Python twin of monetization-java-033 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment import ApplePromotionalOffer, Purchase


def snippet(timestampFromYourServer, SKU_WORLD_MONTHLY,
            signatureFromYourServer, nonceFromYourServer):
    # tag::monetization-java-033[]
    offer = ApplePromotionalOffer()
    offer.setOfferIdentifier("my-intro-offer")
    offer.setKeyIdentifier("A1B2C3D4")
    # The nonce is one of the values your server signs, so it has to be
    # the very one that produced the signature below. A fresh value
    # generated here would never validate.
    offer.setNonce(nonceFromYourServer)
    offer.setSignature(signatureFromYourServer)
    offer.setTimestamp(timestampFromYourServer)

    purchase = Purchase.getInAppPurchase()
    purchase.subscribe(SKU_WORLD_MONTHLY, offer)
    # end::monetization-java-033[]
