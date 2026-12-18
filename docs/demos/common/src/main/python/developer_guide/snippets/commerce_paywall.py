# Python twin of commerce-paywall.
from java.com.codename1.payment import CommerceManager, CommercePackage, CustomerInfo
from java.com.codename1.payment.paywall import Paywall, PaywallListener
from java.com.codename1.ui import CN
from java.java.lang import Thread


# tag::commerce-paywall[]
class _PaywallEvents(PaywallListener):
    def purchaseStarted(self, pkg):
        # the store's purchase sheet is up
        pass

    def purchaseCompleted(self, info):
        # the service confirmed the purchase: unlock the features
        pass

    def purchaseCancelled(self):
        # closed before the purchase was confirmed
        pass

    def restoreCompleted(self, info):
        # check info.isEntitled("pro") after a restore
        pass

    def closed(self):
        # the previous form is showing again
        pass


def show_paywall_in_background():
    def load():
        offering = CommerceManager.getInstance().getOfferings().getCurrent()
        if offering is None:
            return
        CN.callSerially(lambda: Paywall.show(offering, _PaywallEvents()))
    Thread(load).start()
# end::commerce-paywall[]
