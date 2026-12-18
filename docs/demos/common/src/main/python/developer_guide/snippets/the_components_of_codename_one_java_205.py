# Python twin of the-components-of-codename-one-java-205.
from java.com.codename1.javascript import JavascriptContext
from java.com.codename1.ui import BrowserComponent, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-205[]
    hi = Form("BrowserComponent", BorderLayout())
    bc = BrowserComponent()
    bc.setPage("<html lang=\"en\">\n" +
               "    <head>\n" +
               "        <meta charset=\"utf-8\">\n" +
               "    </head>\n" +
               "    <body >\n" +
               "        <p>This will appear twice...</p>\n" +
               "    </body>\n" +
               "</html>", None)
    hi.add(BorderLayout.CENTER, bc)

    def onLoad(e):
        # Create a JavaScript context for this BrowserComponent
        ctx = JavascriptContext(bc)

        pageContent = ctx.get("document.body.innerHTML")
        hi.add(BorderLayout.SOUTH, pageContent)
        hi.revalidate()

    bc.addWebEventListener("onLoad", onLoad)
    hi.show()
    # end::the-components-of-codename-one-java-205[]
