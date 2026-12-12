# Python twin of miscellaneous-features-java-018 (scripts/developer-guide/python_twins.rb).
from java.com.codename1.location import LocationManager


def snippet():
    # tag::miscellaneous-features-java-018[]
    position = LocationManager.getLocationManager().getCurrentLocationSync()
    # end::miscellaneous-features-java-018[]
