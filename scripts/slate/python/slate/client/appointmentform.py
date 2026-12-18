"""One appointment: when, where, what it costs, and what can be changed."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.slate.api import CancelDto
from java.java.lang import System

from slate import telemetry
from slate.calendar import devicecalendar
from slate.client import appointments, times
from slate.net import api, session
from slate.ui import lang, layouts, ui


class AppointmentForm:
    def __init__(self, previous, a):
        self.form = ui.form(a.serviceName(), "Appointment")
        self.page = ui.page()
        ui.back(self.form, previous)
        self._fill(a)
        layouts.broaden(self.page)
        self.form.add(BorderLayout.CENTER, self.page)

    def _fill(self, a):
        from slate.client import bookform, bookedform
        page = self.page
        form = self.form
        page.removeAll()
        page.add(ui.label(appointments.state(a), "SvModeBadge"))
        page.add(ui.label(ui.weekday(a.start()), "SvTitle"))
        page.add(ui.text(times.clock(a.start()) + " - " + times.clock(a.end()), "SvHeading"))
        who = appointments.with_(a)
        if len(who) > 0:
            page.add(ui.text(who, "SvText"))
        page.add(ui.fact("Where", lang.tr("Online") if a.online() else a.locationName()))
        if a.online() and a.meetingUrl() is not None and len(a.meetingUrl()) > 0:
            page.add(ui.link("Join the meeting", "join", lambda e: CN.execute(a.meetingUrl())))
        page.add(ui.fact("Price", ui.money(a.priceCents(), a.currency())))
        page.add(ui.fact("Payment", appointments.payment(a)))
        if a.note() is not None and len(a.note()) > 0:
            page.add(ui.fact("Your note", a.note()))
        if not appointments.upcoming(a):
            ui.relayout(page)
            return
        now = System.currentTimeMillis()
        ui.section(page, "Calendar")
        if devicecalendar.canWrite():
            page.add(ui.secondary("Update in my calendar" if devicecalendar.added(a.id()) else "Add to my calendar",
                                  "add-calendar", lambda e: bookedform.add(form, page, a, 60)))
        if a.icsUrl() is not None and len(a.icsUrl()) > 0:
            # An .ics file opens in whatever calendar the phone or computer uses,
            # including one this app cannot write to.
            page.add(ui.link("Open as a calendar file", "ics",
                             lambda e: CN.execute(session.serverUrl() + a.icsUrl())))
        ui.section(page, "Change")
        if now < a.rescheduleUntil():
            page.add(ui.secondary("Move to another time", "reschedule", lambda e: bookform.reschedule(form, a)))
        else:
            page.add(ui.text(lang.tr("It is too close to the appointment to move it here. "
                                     "Call the business instead."), "SvSmall"))
        if now < a.freeCancelUntil():
            cost = lang.tr("Free to cancel until {0}.", ui.when(a.freeCancelUntil()))
        elif a.depositCents() > 0:
            cost = lang.tr("Cancelling now keeps the deposit of {0}.", ui.money(a.depositCents(), a.currency()))
        else:
            cost = lang.tr("The free cancellation time has passed.")
        page.add(ui.text(cost, "SvSmall"))

        def gone(cancelled):
            telemetry.bookingCancelled()
            devicecalendar.remove(a.id())
            self._fill(cancelled)
            form.showBack()

        def given(why):
            api.appointments().cancel(a.id(), CancelDto(why), Net.to(gone, ui.fail))

        page.add(ui.danger("Cancel appointment", "cancel",
                           lambda e: ui.reason(form, "Cancel appointment", cost, "Cancel appointment", given)))
        ui.relayout(page)


def show(previous, a):
    AppointmentForm(previous, a).form.show()
