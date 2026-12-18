# Python twin of liveActivityUpdate (External-Surfaces.asciidoc).
from java.java.lang import System


def snippet(activity, deliveryState, eta):
    # tag::liveActivityUpdate[]
    activity.update(deliveryState("Arriving now", eta, 0.9))
    # ... and when the delivery completes:
    activity.end(deliveryState("Delivered", System.currentTimeMillis(), 1.0))
    # end::liveActivityUpdate[]
