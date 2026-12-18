# Python twin of commerce-attributes.
from java.com.codename1.payment import CommerceManager
from java.java.lang import Thread


def snippet():
    # tag::commerce-attributes[]
    cm = CommerceManager.getInstance()
    attributes = {}
    attributes["plan_interest"] = "annual"
    attributes["$email"] = "user@example.com"
    attributes["campaign"] = None   # a null value deletes the attribute
    # setAttributes() blocks on the network, so it runs off the EDT.
    Thread(lambda: cm.setAttributes(attributes)).start()
    # end::commerce-attributes[]
