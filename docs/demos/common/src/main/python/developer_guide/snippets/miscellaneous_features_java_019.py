# Python twin of miscellaneous-features-java-019.
from java.com.codename1.location import LocationListener, LocationManager


# tag::miscellaneous-features-java-019[]
class MyListener(LocationListener):
    def locationUpdated(self, location):
        # update UI etc.
        pass

    def providerStateChanged(self, new_state):
        # handle status changes/errors appropriately
        pass


def snippet():
    LocationManager.getLocationManager().setLocationListener(MyListener())
# end::miscellaneous-features-java-019[]
