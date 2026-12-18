# Python twin of the-components-of-codename-one-java-204.
from java.com.codename1.io import Log
from java.com.codename1.ui import BrowserComponent


def snippet():
    location = BrowserComponent().createJSProxy("window.location")
    # tag::the-components-of-codename-one-java-204[]
    location.call("replace", ["https://www.google.com"],
        lambda res: Log.p("Return value was " + str(res))
    )
    # end::the-components-of-codename-one-java-204[]
