# Python twin of step-flow.
from java.com.codename1.components import SpanLabel, StepFlow, ToastBar
from java.com.codename1.ui import Form, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::step-flow[]
    form = Form("Checkout", BorderLayout())
    address = TextField("", "Address")
    flow = (StepFlow()
            .addStep("Shipping", "Where it goes", BoxLayout.encloseY(address))
            .addStep("Payment", None, SpanLabel("Card ending 4242"))
            .addStep("Review", None, SpanLabel("Total 42.00")))
    flow.setStepValidator(lambda f, step: step != 0 or len(address.getText()) > 0)
    flow.addFinishListener(lambda e: ToastBar.showInfoMessage("Order placed"))
    form.add(BorderLayout.CENTER, flow)
    form.show()
    # end::step-flow[]
