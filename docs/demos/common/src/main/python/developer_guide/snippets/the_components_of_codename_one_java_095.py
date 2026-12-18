# Python twin of the-components-of-codename-one-java-095.
from java.com.codename1.ui import BrowserComponent, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-095[]
    hi = Form("Browser", BorderLayout())
    browser = BrowserComponent()
    browser.setURL("https://www.codenameone.com/")
    hi.add(BorderLayout.CENTER, browser)
    # end::the-components-of-codename-one-java-095[]
