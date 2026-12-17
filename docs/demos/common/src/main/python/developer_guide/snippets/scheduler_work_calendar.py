# Python twin of scheduler-work-calendar (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.scheduling import TimeMath, WorkCalendar
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Scheduler
from java.java.lang import System
from java.java.time import ZoneId


def snippet():
    # tag::scheduler-work-calendar[]
    zone = ZoneId.systemDefault()
    hours = WorkCalendar(zone)
    # 08:30 to 12:00 and 13:00 to 17:30, Monday to Friday.
    hours.setWorkingHours(8 * 60 + 30, 12 * 60, 13 * 60, 17 * 60 + 30)
    # Saturday mornings.
    hours.setWorkingDay(6, True)
    hours.setWorkingHours(6, [9 * 60, 13 * 60])
    hours.addHoliday(TimeMath.epochDay(System.currentTimeMillis(), zone) + 3)

    scheduler = Scheduler()
    scheduler.setWorkCalendar(hours)
    scheduler.setView(Scheduler.View.WORK_WEEK)

    form = Form("Working hours", BorderLayout())
    form.add(BorderLayout.CENTER, scheduler)
    form.show()
    # end::scheduler-work-calendar[]
