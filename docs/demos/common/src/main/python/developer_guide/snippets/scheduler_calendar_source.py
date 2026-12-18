# Python twin of scheduler-calendar-source (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.calendar import CalendarInfo, LocalCalendarSource
from java.com.codename1.scheduling import CalendarScheduleModel
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Scheduler
from java.java.time import ZoneId


def snippet():
    # tag::scheduler-calendar-source[]
    source = LocalCalendarSource.getInstance()
    model = CalendarScheduleModel(source, ZoneId.systemDefault())

    def addCalendars(page):
        for calendar in page.getItems():
            model.addCalendar(calendar)
    source.listCalendars(CalendarInfo.ContentType.EVENTS, None).ready(addCalendars)

    scheduler = Scheduler(model)
    form = Form("My calendars", BorderLayout())
    form.add(BorderLayout.CENTER, scheduler)
    form.show()
    # end::scheduler-calendar-source[]
