# Python twin of the-components-of-codename-one-java-214.
from java.com.codename1.io import Log
from java.com.codename1.ui import Calendar, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.java.util import Date


def snippet():
    # tag::the-components-of-codename-one-java-214[]
    hi = Form("Calendar", BorderLayout())
    cld = Calendar()
    cld.addActionListener(lambda e: Log.p("You picked: " + str(Date(cld.getSelectedDay()))))
    hi.add(BorderLayout.CENTER, cld)
    hi.show()
    # end::the-components-of-codename-one-java-214[]
