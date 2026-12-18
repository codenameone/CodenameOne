# Python twin of action-sheet.
from java.com.codename1.io import Log
from java.com.codename1.ui import Sheet


def snippet():
    # tag::action-sheet[]
    sheet = Sheet(None, "Photo")
    sheet.addAction("Share", lambda e: Log.p("Share"))
    sheet.addAction("Duplicate", lambda e: Log.p("Duplicate"))
    sheet.addDestructiveAction("Delete", lambda e: Log.p("Delete"))
    sheet.show()
    # end::action-sheet[]
