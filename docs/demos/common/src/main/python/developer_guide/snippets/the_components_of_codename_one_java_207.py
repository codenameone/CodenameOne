# Python twin of the-components-of-codename-one-java-207.
from java.com.codename1.javascript import JavascriptContext
from java.com.codename1.ui import BrowserComponent, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-207[]
    hi = Form("BrowserComponent", BorderLayout())
    bc = BrowserComponent()
    bc.setPage("<html lang=\"en\">\n" +
               "    <head>\n" +
               "        <meta charset=\"utf-8\">\n" +
               "    </head>\n" +
               "    <body >\n" +
               "        <p>Please Wait...</p>\n" +
               "    </body>\n" +
               "</html>", None)
    hi.add(BorderLayout.CENTER, bc)

    def onLoad(e):
        # the destination fires onLoad too, so stop listening before navigating
        bc.removeWebEventListener("onLoad", onLoad)

        # Create a JavaScript context for this BrowserComponent
        ctx = JavascriptContext(bc)

        jo = ctx.get("window")
        jo.set("location", "https://www.codenameone.com/")

    bc.addWebEventListener("onLoad", onLoad)
    hi.show()
    # end::the-components-of-codename-one-java-207[]
