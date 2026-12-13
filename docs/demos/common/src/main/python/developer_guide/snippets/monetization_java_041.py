# Python twin of monetization-java-041.
from java.com.codename1.components import ToastBar
from java.com.codename1.payment import Purchase, PurchaseCallback
from java.com.codename1.ui import FontImage


class RentalStore(PurchaseCallback):
    PRODUCTS = ["rental.monthly"]

    def __init__(self):
        self.current = None

    def showRentalStatus(self):
        # Rebuilds the rental label from the stored receipts; the form's own code.
        pass

    # tag::monetization-java-041[]
    def itemPurchased(self, sku):
        # Nothing reads receipts off this instance until after the call below,
        # so its cache loads from storage once the synchronization has written
        # there -- which is the point of not holding a Purchase around.
        iap = Purchase.getInAppPurchase()

        # Reload the receipts from the store. This answers false when the receipt
        # could not be submitted or fetched, and the receipt then stays pending --
        # so the expiry date below would be stale, or the epoch. Do not announce a
        # success that did not happen.
        if not iap.synchronizeReceiptsSync(0):
            ToastBar.showErrorMessage("Could not confirm the purchase yet -- it will retry.")
            return
        ToastBar.showMessage("Your subscription has been extended to "
                             + str(iap.getExpiryDate(self.PRODUCTS)), FontImage.MATERIAL_THUMB_UP)

        # The form the user is looking at still shows the status from before the
        # purchase. The toast is not a substitute for repainting it.
        #
        # iOS registers its StoreKit observer during initialization, so an
        # unfinished transaction can be re-delivered here before start() has
        # built the form. The label is a field and is safe to set; the form may
        # not exist yet, and start() paints it from the same method anyway.
        self.showRentalStatus()
        if self.current is not None:
            self.current.revalidate()
    # end::monetization-java-041[]

    def itemPurchaseError(self, sku, error_message):
        ToastBar.showErrorMessage("Failure occurred: " + error_message)

    def itemRefunded(self, sku):
        pass
