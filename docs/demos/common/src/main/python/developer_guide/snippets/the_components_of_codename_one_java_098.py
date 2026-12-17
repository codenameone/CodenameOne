# Python twin of the-components-of-codename-one-java-098.
from java.com.codename1.ui import BrowserComponent, Display, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-098[]
    hi = Form("BrowserComponent", BorderLayout())
    bc = BrowserComponent()
    bc.setPage("<html lang=\"en\">\n" +
               "    <head>\n" +
               "        <meta charset=\"utf-8\">\n" +
               "        <script>\n" +
               "          function  fnc(message) {\n" +
               "         document.write(message);\n" +
               "            };\n" +
               "        </script>\n" +
               "    </head>\n" +
               "    <body >\n" +
               "        <p><a href=\"http://click\">Demo</a></p>\n" +
               "    </body>\n" +
               "</html>", None)
    hi.add(BorderLayout.CENTER, bc)

    def onNavigate(url):
        if url.startswith("http://click"):
            Display.getInstance().callSerially(lambda: bc.execute("fnc('<p>You clicked!</p>')"))
            return False
        return True

    bc.setBrowserNavigationCallback(onNavigate)
    # end::the-components-of-codename-one-java-098[]
