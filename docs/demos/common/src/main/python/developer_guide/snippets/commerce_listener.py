# Python twin of commerce-listener.
from java.com.codename1.payment import CommerceManager


def snippet():
    # tag::commerce-listener[]
    def on_info(evt):
        # Called on the EDT. The source is the new customer information.
        info = evt.getSource()
        pro = info.isEntitled("pro")
        # show or hide the paid features to match

    CommerceManager.getInstance().addCustomerInfoListener(on_info)
    # end::commerce-listener[]
