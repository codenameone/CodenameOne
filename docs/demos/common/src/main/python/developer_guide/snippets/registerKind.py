# Python twin of registerKind (External-Surfaces.asciidoc).
from java.com.codename1.surfaces import Surfaces, WidgetKind, WidgetSize


def snippet():
    # tag::registerKind[]
    Surfaces.registerWidgetKind(WidgetKind("delivery_status")
            .setDisplayName("Delivery")
            .setDescription("Track your order")
            .addSupportedSize(WidgetSize.SMALL)
            .addSupportedSize(WidgetSize.MEDIUM))
    # end::registerKind[]
