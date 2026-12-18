# Python twin of the-components-of-codename-one-java-203.
from java.com.codename1.ui import BrowserComponent


def snippet():
    location = BrowserComponent().createJSProxy("window.location")
    # tag::the-components-of-codename-one-java-203[]
    location.set("href", "https://www.google.com")
    # end::the-components-of-codename-one-java-203[]
