# Python twin of commerce-analytics-event.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.ui import CN
from java.java.lang import Thread


def snippet():
    # tag::commerce-analytics-event[]
    cm = CommerceManager.getInstance()

    def load():
        offering = cm.getOfferings("onboarding").getCurrent()
        if offering is None or offering.getAnnual() is None:
            return
        annual = offering.getAnnual()

        def track():
            # The names the built-in paywall uses, so the reports read the same.
            cm.analyticsEvent("paywall_view", offering.getId(), None, None, None, None)
            cm.analyticsEvent("paywall_package_selected", offering.getId(),
                              annual.getId(), annual.getProductId(), None, None)
            # purchase(CommercePackage) labels the purchase events by itself.
            cm.purchase(annual)

        CN.callSerially(track)

    Thread(load).start()
    # end::commerce-analytics-event[]
