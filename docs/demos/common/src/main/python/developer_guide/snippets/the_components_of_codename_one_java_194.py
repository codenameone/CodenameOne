# Python twin of the-components-of-codename-one-java-194.
from java.com.codename1.javascript import JavascriptContext
from java.com.codename1.ui import BrowserComponent


def snippet():
    # tag::the-components-of-codename-one-java-194[]
    ctx = JavascriptContext(BrowserComponent())
    window = ctx.get("window")
    # end::the-components-of-codename-one-java-194[]
