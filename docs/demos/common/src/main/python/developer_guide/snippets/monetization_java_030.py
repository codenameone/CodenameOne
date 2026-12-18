# Python twin of monetization-java-030.
from java.com.codename1.components import ToastBar
from java.com.codename1.payment import PurchaseCallback
from java.com.codename1.ui import FontImage


# tag::monetization-java-030[]
class StoreCallback(PurchaseCallback):
    def itemPurchased(self, sku):
        ToastBar.showMessage("Thanks. You now own the world", FontImage.MATERIAL_THUMB_UP)

    def itemPurchaseError(self, sku, error_message):
        ToastBar.showErrorMessage("Failure occurred: " + error_message)
# end::monetization-java-030[]

    def itemRefunded(self, sku):
        pass
