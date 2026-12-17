# Python twin of monetization-java-102 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import SpanLabel
from java.com.codename1.payment import Purchase


def snippet(PRODUCTS):
    # tag::monetization-java-102[]
    # A field, not a local: the synchronization at the end of start() and the
    # button above both have to reach this label.
    rentalStatus = SpanLabel()

    def addExpiryLabel(hi):
        # The receipts already on the device answer this with no round trip,
        # so the label is right the moment the form appears rather than after
        # the first synchronization comes back.
        showRentalStatus()
        hi.add(rentalStatus)

    def showRentalStatus():
        iap = Purchase.getInAppPurchase()
        if iap.isSubscribed(PRODUCTS):
            rentalStatus.setText("World rental expires " + str(iap.getExpiryDate(PRODUCTS)))
        else:
            rentalStatus.setText("You do not currently have a subscription to the world")
    # end::monetization-java-102[]
