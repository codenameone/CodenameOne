# Python twin of the-components-of-codename-one-java-111.
from java.com.codename1.ui import BrowserComponent, Form, TextField
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-111[]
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
               "        <p>Demo</p>\n" +
               "    </body>\n" +
               "</html>", None)
    tf = TextField()
    (hi.add(BorderLayout.CENTER, bc)
        .add(BorderLayout.SOUTH, tf))
    bc.addWebEventListener("onLoad", lambda e: bc.execute("fnc('<p>Hello World</p>')"))
    tf.addActionListener(lambda e: bc.execute("fnc('<p>" + tf.getText() + "</p>')"))
    hi.show()
    # end::the-components-of-codename-one-java-111[]
