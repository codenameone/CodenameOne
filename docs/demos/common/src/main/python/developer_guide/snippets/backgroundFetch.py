# Python twin of backgroundFetch (External-Surfaces.asciidoc).
from java.java.lang import Boolean


def snippet(deadline, onComplete, publishDeliveryTimeline):
    # tag::backgroundFetch[]
    # fetch fresh data, then re-publish the timeline
    publishDeliveryTimeline()
    onComplete.onSucess(Boolean.TRUE)
    # end::backgroundFetch[]
