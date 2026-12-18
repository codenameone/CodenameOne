# Python twin of commerce-purchase-package.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-purchase-package[]
    cm = CommerceManager.getInstance()

    def on_info(evt):
        if evt.getSource().isEntitled("pro"):
            # the purchase was validated: unlock the paid features
            pass

    cm.addCustomerInfoListener(on_info)

    def buy():
        current = cm.getOfferings().getCurrent()
        if current is not None and current.getAnnual() is not None:
            CN.callSerially(lambda: cm.purchase(current.getAnnual()))

    Thread(buy).start()
    # end::commerce-purchase-package[]
