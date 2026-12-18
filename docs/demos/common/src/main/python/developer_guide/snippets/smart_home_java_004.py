# Python twin of smart-home-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.home import SmartHome, SubscriptionRequest, Trait, TraitReadRequest


def snippet(lamp, label):
    # tag::smart-home-java-004[]
    resync = (TraitReadRequest()
            .add(lamp, lamp.getPrimaryService(), Trait.ON_OFF)
            .add(lamp, lamp.getPrimaryService(), Trait.BRIGHTNESS))
    request = (SubscriptionRequest()
            .add(lamp, lamp.getPrimaryService(), Trait.ON_OFF)
            .add(lamp, lamp.getPrimaryService(), Trait.BRIGHTNESS)
            .setDeliverInitialValues(True))

    def on_batch(batch):
        if batch.isResyncRequired():
            # Changes were missed, so everything not in this batch
            # is stale. Ignoring this leaves a screen showing
            # values from before the gap, indefinitely.
            SmartHome.getInstance().read(resync)
        for reading in batch.getReadings():
            label.setText(str(reading.getValue()))

    subscription = SmartHome.getInstance().subscribe(request, on_batch)
    # end::smart-home-java-004[]
    return subscription
