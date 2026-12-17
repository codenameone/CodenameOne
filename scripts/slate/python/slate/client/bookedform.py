"""What the client sees after booking: the appointment, and a way to keep it."""
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout

from slate import telemetry
from slate.calendar import devicecalendar
from slate.client import appointments, times
from slate.ui import layouts, nav, ui


def show(a, policy):
    from slate.client import appointmentform
    f = ui.form("Booked", "Booked")
    ui.back(f, nav.home)
    page = ui.page()
    page.add(ui.banner(FontImage.MATERIAL_EVENT_AVAILABLE, a.serviceName(),
                       ui.weekday(a.start()) + ui.DOT + times.clock(a.start()) + " " + appointments.with_(a),
                       "SvBannerIconGood"))
    page.add(ui.text(appointments.payment(a), "SvText"))
    alarm = 60 if policy is None else max(60, policy.reminderHours() * 60 // 24)
    if devicecalendar.canWrite():
        page.add(ui.primary("Add to my calendar", "add-calendar", lambda e: add(f, page, a, alarm)))
    page.add(ui.secondary("See the appointment", "details", lambda e: appointmentform.show(nav.build(), a)))
    page.add(ui.link("Done", "done", lambda e: nav.home()))
    layouts.broaden(page)
    f.add(BorderLayout.CENTER, page)
    f.show()


def add(form, page, a, alarm):
    def saved(ok):
        if ok:
            telemetry.addedToCalendar()
            ui.say("Added to your calendar, with a reminder")
        else:
            ui.say("The calendar could not be reached. Calendar access may be off in Settings.")

    devicecalendar.save(a, a.serviceName() + " " + appointments.with_(a), alarm, saved)
