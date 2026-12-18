# Python twin of activity-timeline.
from java.com.codename1.components import ActivityTimeline
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::activity-timeline[]
    form = Form("Order", BoxLayout.y())
    tracking = (ActivityTimeline()
                .addStep("Order placed", "We received your order", "9:02", ActivityTimeline.DONE)
                .addStep("Shipped", "Left the warehouse", "13:40", ActivityTimeline.DONE)
                .addStep("Out for delivery", None, None, ActivityTimeline.CURRENT)
                .addStep("Delivered", None, None, ActivityTimeline.PENDING))
    form.add(tracking)
    form.show()
    # when the status changes
    tracking.setState(2, ActivityTimeline.DONE)
    tracking.setState(3, ActivityTimeline.CURRENT)
    # end::activity-timeline[]
