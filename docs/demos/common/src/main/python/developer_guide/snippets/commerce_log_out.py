# Python twin of commerce-log-out.
from java.com.codename1.payment import CommerceManager
from java.java.lang import Thread


def snippet():
    # tag::commerce-log-out[]
    cm = CommerceManager.getInstance()
    cm.logOut()
    # The device may still hold purchases of its store account. Refreshing
    # attaches them to the new anonymous customer.
    Thread(lambda: cm.refresh()).start()
    # end::commerce-log-out[]
