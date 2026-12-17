# Python twin of scheduler-first (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.scheduling import DefaultScheduleModel, ScheduleItem, TimeMath
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Scheduler
from java.java.lang import System
from java.java.time import ZoneId


def snippet():
    # tag::scheduler-first[]
    zone = ZoneId.systemDefault()
    today = TimeMath.epochDay(System.currentTimeMillis(), zone)

    model = DefaultScheduleModel()
    model.addItem(ScheduleItem("standup", "Stand-up",
                               TimeMath.at(today, 9 * 60, zone), TimeMath.at(today, 9 * 60 + 30, zone)))
    model.addItem(ScheduleItem("review", "Design review",
                               TimeMath.at(today, 13 * 60, zone), TimeMath.at(today, 14 * 60 + 30, zone))
                  .setDetail("Room 2"))
    model.addItem(ScheduleItem("offsite", "Offsite",
                               TimeMath.startOfEpochDay(today + 1, zone), TimeMath.startOfEpochDay(today + 2, zone))
                  .setAllDay(True))

    scheduler = Scheduler(model)
    scheduler.setView(Scheduler.View.WEEK)

    form = Form("Schedule", BorderLayout())
    form.add(BorderLayout.CENTER, scheduler)
    form.show()
    # end::scheduler-first[]
