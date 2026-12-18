# Python twin of the-components-of-codename-one-java-202.
from java.com.codename1.io import Log
from java.com.codename1.ui import BrowserComponent


def snippet():
    location = BrowserComponent().createJSProxy("window.location")
    # tag::the-components-of-codename-one-java-202[]
    href = location.getAndWait("href")
    Log.p("location.href=" + str(href))
    # end::the-components-of-codename-one-java-202[]
