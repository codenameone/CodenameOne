# Python twin of network-connectivity-java-010 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.io.wifi import WiFi, WiFiSecurity


def snippet():
    # tag::network-connectivity-java-010[]
    def on_connect_result(connected, error):
        if not connected:
            Log.e(error)
            return
        # ssid is now joined

    WiFi.connect("MyAccessPoint", "s3cret!", WiFiSecurity.WPA_PSK, on_connect_result)
    # end::network-connectivity-java-010[]
