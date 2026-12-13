# Python twin of schedule-print (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Dialog
from java.com.codename1.ui.scheduler import Scheduler, SchedulePrinter


def snippet():
    # tag::schedule-print[]
    scheduler = Scheduler()
    printer = SchedulePrinter(scheduler)
    printer.setTitle("Week 12")

    # One picture of all of it, to share.
    picture = printer.renderImage(2000)

    # Or page by page.
    for page in range(printer.getPageCount()):
        sheet = printer.renderPage(page)

    # Or to the platform's print dialog.
    def onResult(result):
        if result.isFailed():
            Dialog.show("Print", result.getError(), "OK", None)
    printer.print(onResult)
    # end::schedule-print[]
