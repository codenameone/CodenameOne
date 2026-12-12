# Python twin of commerce-quick-start.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.payment.paywall import Paywall
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-quick-start[]
    cm = CommerceManager.getInstance()
    if cm.isEntitled("pro"):
        # unlock the paid features here
        pass
    else:
        # getOfferings() blocks on the network, so it runs on a thread of
        # its own and the paywall is shown back on the EDT.
        def load():
            current = cm.getOfferings().getCurrent()
            if current is not None:
                CN.callSerially(lambda: Paywall.show(current, None))

        Thread(load).start()
    # end::commerce-quick-start[]
