# Python twin of commerce-currency.
from java.com.codename1.payment import CommerceManager


def snippet():
    # tag::commerce-currency[]
    info = CommerceManager.getInstance().getCustomerInfo()
    gems = info.getCurrencyBalance("GEMS")   # 0 when the customer holds none
    all = info.getCurrencies()
    # end::commerce-currency[]
