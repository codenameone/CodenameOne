# Python twin of commerce-offerings.
from java.com.codename1.payment import CommerceManager
from java.java.lang import Thread


def snippet():
    # tag::commerce-offerings[]
    cm = CommerceManager.getInstance()

    def load():
        # Pass null, or call getOfferings(), for the default offerings.
        offerings = cm.getOfferings("onboarding")
        current = offerings.getCurrent()
        if current is None:
            return
        monthly = current.getMonthly()
        annual = current.getAnnual()
        for pkg in current.getPackages():
            period = pkg.getPeriod()             # "P1M", "P1Y"
            if pkg.isEligibleForIntro() and pkg.getTrialPeriod() is not None:
                # this customer can still take the free trial
                pass
            if pkg.getProduct() is not None:
                # the store's localized price
                price = pkg.getProduct().getLocalizedPrice()

    Thread(load).start()
    # end::commerce-offerings[]
