# Python twin of commerce-web-purchase.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-web-purchase[]
    cm = CommerceManager.getInstance()

    def load():
        current = cm.getOfferings().getCurrent()
        if current is None or current.getMonthly() is None:
            return
        pkg = current.getMonthly()

        def buy():
            if cm.isWebPurchase(pkg):
                # No store on this platform: purchase(pkg) opens the
                # hosted checkout itself, as purchaseOnWeb(pkg) does.
                pass
            cm.purchase(pkg)

        CN.callSerially(buy)

    Thread(load).start()
    # end::commerce-web-purchase[]
