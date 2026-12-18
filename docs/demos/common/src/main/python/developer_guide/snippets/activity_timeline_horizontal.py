# Python twin of activity-timeline-horizontal.
from java.com.codename1.components import ActivityTimeline
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::activity-timeline-horizontal[]
    form = Form("Checkout", BoxLayout.y())
    checkout = (ActivityTimeline(True)
                .addStep("Cart", None, None, ActivityTimeline.DONE)
                .addStep("Shipping", None, None, ActivityTimeline.CURRENT)
                .addStep("Payment", None, None, ActivityTimeline.PENDING)
                .addStep("Review", None, None, ActivityTimeline.PENDING))
    form.add(checkout)
    form.show()
    # end::activity-timeline-horizontal[]
