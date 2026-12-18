# Python twin of commerce-log-in.
from java.com.codename1.payment import CommerceManager
from java.java.lang import Thread


def snippet():
    # tag::commerce-log-in[]
    cm = CommerceManager.getInstance()
    accountId = "account-1234"   # your own id for the signed-in user

    # logIn() blocks on the network, so it runs off the EDT.
    def log_in():
        if cm.logIn(accountId):
            # Purchases made before signing in now belong to the account,
            # and the account's purchases from other platforms unlock here.
            cm.refresh()
        else:
            # The service did not accept the change. The previous id is
            # still current and the call can be repeated.
            pass

    Thread(log_in).start()
    # end::commerce-log-in[]
