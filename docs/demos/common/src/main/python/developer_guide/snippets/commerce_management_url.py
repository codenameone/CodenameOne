# Python twin of commerce-management-url.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-management-url[]
    cm = CommerceManager.getInstance()

    # fetchManagementUrl() asks for a billing portal when the subscription
    # was bought on the web, so it blocks and runs off the EDT.
    def load():
        url = cm.fetchManagementUrl()
        if url is not None:
            CN.callSerially(lambda: CN.execute(url))

    Thread(load).start()
    # end::commerce-management-url[]
