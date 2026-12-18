# Python twin of the-components-of-codename-one-java-206.
from java.com.codename1.javascript import JavascriptContext
from java.com.codename1.ui import BrowserComponent


def snippet():
    ctx = JavascriptContext(BrowserComponent())
    # tag::the-components-of-codename-one-java-206[]
    outerWidth = ctx.get("window.outerWidth")
    # end::the-components-of-codename-one-java-206[]
