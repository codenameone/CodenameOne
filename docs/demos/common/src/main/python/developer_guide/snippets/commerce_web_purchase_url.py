# Python twin of commerce-web-purchase-url.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-web-purchase-url[]
    cm = CommerceManager.getInstance()

    def load():
        current = cm.getOfferings().getCurrent()
        if current is None or current.getAnnual() is None:
            return
        # Blocking. Null return addresses use the service's own pages.
        url = cm.getWebPurchaseUrl(current.getAnnual(),
                                   "https://example.com/thanks", "https://example.com/pricing")
        if url is not None:
            CN.callSerially(lambda: CN.execute(url))

    Thread(load).start()
    # end::commerce-web-purchase-url[]
