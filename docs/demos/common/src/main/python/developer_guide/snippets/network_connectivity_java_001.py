# Python twin of network-connectivity-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io.wifi import WiFi


def snippet():
    # tag::network-connectivity-java-001[]
    if WiFi.isInfoSupported():
        ssid = WiFi.getCurrentSSID()  # e.g. "Codename One"
        bssid = WiFi.getBSSID()  # "aa:bb:cc:11:22:33"
        gw = WiFi.getGateway()  # "192.168.1.1"
        ip = WiFi.getIp()  # "192.168.1.42"
    # end::network-connectivity-java-001[]
