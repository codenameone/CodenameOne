# Python twin of maps-java-012 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.maps.spi import MapProviderRegistry


def snippet():
    # tag::maps-java-012[]
    MapProviderRegistry.setProviderOrder(["google", "web", "vector"])
    # end::maps-java-012[]
