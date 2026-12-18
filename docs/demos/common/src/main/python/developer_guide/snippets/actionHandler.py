# Python twin of actionHandler (External-Surfaces.asciidoc).
from java.com.codename1.surfaces import Surfaces
from java.com.codename1.ui import Dialog


def snippet(showOrderForm):
    # tag::actionHandler[]
    def on_action(evt):
        if evt.getActionId() == "open_order":
            orderId = evt.getParams().get("orderId")
            showOrderForm(orderId)
        else:
            Dialog.show("Surface Action", "Action " + str(evt.getActionId())
                    + " from " + str(evt.getSource())
                    + ", cold start: " + str(evt.isColdStart()), "OK", None)

    Surfaces.setActionHandler(on_action)
    # end::actionHandler[]
