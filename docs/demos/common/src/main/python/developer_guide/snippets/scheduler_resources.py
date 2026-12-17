# Python twin of scheduler-resources (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.scheduling import DefaultScheduleModel, ScheduleItem, ScheduleResource, TimeMath
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Scheduler
from java.java.lang import System
from java.java.time import ZoneId


def snippet():
    # tag::scheduler-resources[]
    zone = ZoneId.systemDefault()
    today = TimeMath.epochDay(System.currentTimeMillis(), zone)

    model = DefaultScheduleModel()
    model.addResource(ScheduleResource("ana", "Ana").setDetail("Stylist"))
    model.addResource(ScheduleResource("ben", "Ben").setDetail("Colourist"))

    # The hours Ana works, drawn as a band under her bookings.
    model.addItem(ScheduleItem("ana-shift", "",
                               TimeMath.at(today, 9 * 60, zone), TimeMath.at(today, 17 * 60, zone))
                  .setResourceId("ana").setKind(ScheduleItem.Kind.BACKGROUND))
    model.addItem(ScheduleItem("cut", "Cut and finish",
                               TimeMath.at(today, 10 * 60, zone), TimeMath.at(today, 11 * 60, zone))
                  .setResourceId("ana"))
    # Time taken by another calendar: hatched, and nobody's to move.
    model.addItem(ScheduleItem("dentist", "Busy",
                               TimeMath.at(today, 12 * 60, zone), TimeMath.at(today, 13 * 60, zone))
                  .setResourceId("ben").setKind(ScheduleItem.Kind.BLOCKED))

    scheduler = Scheduler(model)
    scheduler.setViews(Scheduler.View.RESOURCE_DAY, Scheduler.View.RESOURCE_TIMELINE)
    scheduler.setView(Scheduler.View.RESOURCE_DAY)

    form = Form("Team", BorderLayout())
    form.add(BorderLayout.CENTER, scheduler)
    form.show()
    # end::scheduler-resources[]
