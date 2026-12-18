# Python twin of monetization-java-032.
from java.com.codename1.components import ToastBar
from java.com.codename1.payment import PurchaseCallback
from java.com.codename1.ui import FontImage


class WorldShop(PurchaseCallback):
    def __init__(self):
        self.worlds = 0

    def addWorld(self):
        self.worlds += 1

    def getNumWorlds(self):
        return self.worlds

    # tag::monetization-java-032[]
    def itemPurchased(self, sku):
        self.addWorld()
        ToastBar.showMessage("Thanks. You now own " + str(self.getNumWorlds()) + " worlds",
                             FontImage.MATERIAL_THUMB_UP)
    # end::monetization-java-032[]

    def itemPurchaseError(self, sku, error_message):
        ToastBar.showErrorMessage("Failure occurred: " + error_message)

    def itemRefunded(self, sku):
        pass
