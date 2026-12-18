# Python twin of the-components-of-codename-one-java-201.
from java.com.codename1.io import Log
from java.com.codename1.ui import BrowserComponent


def snippet():
    location = BrowserComponent().createJSProxy("window.location")
    # tag::the-components-of-codename-one-java-201[]
    location.get("href", lambda res: Log.p("location.href=" + str(res)))
    # end::the-components-of-codename-one-java-201[]
