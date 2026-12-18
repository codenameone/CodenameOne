# Python twin of commerce-customer-info.
from java.com.codename1.payment import CommerceManager


def snippet():
    # tag::commerce-customer-info[]
    info = CommerceManager.getInstance().getCustomerInfo()
    pro = info.getEntitlement("pro")
    if pro is not None and pro.isActive():
        product = pro.getProductId()    # the product that granted it
        store = pro.getStore()          # where it was bought
        expires = pro.getExpiresDate()  # 0 for a lifetime purchase
        renews = pro.isWillRenew()
        period = pro.getPeriodType()    # trial, introductory or normal
    for sku in info.getActiveSubscriptions():
        # one line per subscription on an account screen
        pass
    # end::commerce-customer-info[]
