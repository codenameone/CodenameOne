# Python twin of commerce-customer-center.
from java.com.codename1.payment.center import CustomerCenter


def snippet():
    # tag::commerce-customer-center[]
    # Safe on any thread: the configuration is fetched in the background
    # and the form is shown on the EDT.
    CustomerCenter.show()
    # end::commerce-customer-center[]
