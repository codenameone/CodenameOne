# Python twin of commerce-refresh.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-refresh[]
    cm = CommerceManager.getInstance()

    # refresh() blocks on the network, so it runs off the EDT.
    def refresh():
        cm.refresh()

        def check():
            if cm.isDegraded():
                # The service gave no answer. isEntitled() is answering
                # from the stored answer and the store's own receipts.
                pass
            pro = cm.isEntitled("pro")

        CN.callSerially(check)

    Thread(refresh).start()
    # end::commerce-refresh[]
