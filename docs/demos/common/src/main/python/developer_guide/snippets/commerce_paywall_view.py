# Python twin of commerce-paywall-view.
from java.com.codename1.payment import CommerceManager
from java.com.codename1.payment.paywall import Paywall, PaywallView
from java.com.codename1.ui import CN, Display, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.java.lang import Thread


def snippet():
    # tag::commerce-paywall-view[]
    def load():
        offering = CommerceManager.getInstance().getOfferings().getCurrent()

        def show():
            previous = Display.getInstance().getCurrent()
            # Start from the built-in document and change it, or pass a
            # document of your own as a parsed JSON map.
            document = Paywall.createDefault(offering)
            view = PaywallView(offering, document)
            upgrade = Form("Upgrade", BorderLayout())
            upgrade.add(BorderLayout.CENTER, view)
            view.setCloseHandler(lambda: previous.showBack())
            upgrade.show()

        CN.callSerially(show)

    Thread(load).start()
    # end::commerce-paywall-view[]
