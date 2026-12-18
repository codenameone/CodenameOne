# Python twin of the-components-of-codename-one-java-195.
from java.com.codename1.io import Log
from java.com.codename1.ui import BrowserComponent


def snippet():
    bc = BrowserComponent()
    # tag::the-components-of-codename-one-java-195[]
    bc.execute(
        "callback.onSuccess(3+4)",
        lambda res: Log.p("The result was " + str(res.getInt()))
    )
    # end::the-components-of-codename-one-java-195[]
