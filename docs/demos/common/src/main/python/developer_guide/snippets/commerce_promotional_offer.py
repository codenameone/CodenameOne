# Python twin of commerce-promotional-offer.
from java.com.codename1.payment import CommerceManager


def snippet():
    # tag::commerce-promotional-offer[]
    cm = CommerceManager.getInstance()
    # The ids are the ones App Store Connect shows for the offer.
    if not cm.purchaseWithPromotionalOffer("pro_monthly", "winback_50"):
        # No signature was available, so nothing was bought. Sell the
        # product at its regular price instead.
        cm.subscribe("pro_monthly")
    # end::commerce-promotional-offer[]
