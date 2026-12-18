# Python twin of publishTimeline (External-Surfaces.asciidoc).
from java.com.codename1.surfaces import Surfaces, WidgetTimeline
from java.java.lang import System
from java.java.util import Date


def snippet(buildDeliveryLayout, deliveryState):
    # tag::publishTimeline[]
    now = System.currentTimeMillis()
    eta = now + 4 * 60000
    timeline = (WidgetTimeline()
            .setContent(buildDeliveryLayout())
            .addEntry(Date(now), deliveryState("Preparing your order", eta, 0.1))
            .addEntry(Date(now + 60000), deliveryState("Out for delivery", eta, 0.4))
            .addEntry(Date(now + 3 * 60000), deliveryState("Arriving now", eta, 0.9))
            .addEntry(Date(eta), deliveryState("Delivered", eta, 1.0))
            .setReloadPolicy(WidgetTimeline.RELOAD_AT_END))
    Surfaces.publish("delivery_status", timeline)
    # end::publishTimeline[]
