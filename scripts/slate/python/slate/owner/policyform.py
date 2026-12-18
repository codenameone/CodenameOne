"""The booking rules, with a preview of what they would allow tomorrow."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.slate.api import PolicyDto, PreviewRequestDto
from java.java.lang import System

from slate.client import reasons, times
from slate.net import api
from slate.owner.catalogform import num, number
from slate.ui import lang, layouts, ui


class PolicyForm:
    def __init__(self, previous):
        self.form = ui.form("Booking rules", "Policy")
        self.page = ui.page()
        self.preview = Container(BoxLayout.y())
        self.packing = "ANY"
        self.loaded = None
        self.serviceId = ""
        self.locationId = ""
        self.f = {}
        ui.back(self.form, previous)
        self.form.add(BorderLayout.CENTER, self.page)
        self.preview.setName("preview")
        api.business().policy(Net.to(self._fill, ui.fail))
        api.owner().services(Net.to(self._services, ui.fail))
        api.business().locations(Net.to(self._locations, ui.fail))

    def _locations(self, found):
        if len(found) > 0:
            self.locationId = found[0].id()

    def _services(self, services):
        if len(services) > 0:
            self.serviceId = services[0].id()

    def _num(self, key, caption, name, value):
        self.f[key] = number(self.page, caption, name, value)

    def _fill(self, p):
        self.loaded = p
        self.packing = "ANY" if p.packing() is None else p.packing()
        page = self.page
        page.removeAll()
        ui.section(page, "Starts")
        self._num("step", "Start times every, minutes", "step", p.stepMinutes())
        self._num("notice", "Book at least, minutes ahead", "notice", p.minNoticeMinutes())
        self._num("horizon", "Book at most, days ahead", "horizon", p.horizonDays())
        page.add(ui.label("Packing", "SvLabel"))

        def packed(chosen):
            self.packing = chosen

        page.add(ui.choice("packing", ["Any free start", "Next to other bookings"], ["ANY", "TIGHT"],
                           self.packing, packed))
        self._num("usableGap", "Never leave a gap shorter than, minutes", "usable-gap", p.minUsableGapMinutes())
        ui.section(page, "Clients")
        self._num("clientGap", "Between one client's appointments, minutes", "client-gap", p.clientGapMinutes())
        self._num("clientPerDay", "Appointments a client may have a day", "client-per-day", p.clientPerDay())
        self._num("hold", "A chosen time is held for, minutes", "hold", p.holdMinutes())
        ui.section(page, "Money and changes")
        self._num("deposit", "Deposit, percent", "deposit", p.depositPercent())
        self._num("cancel", "Free to cancel until, hours before", "cancel", p.cancelHours())
        self._num("reschedule", "Can be moved until, hours before", "reschedule", p.rescheduleHours())
        self._num("noShow", "No-show fee, percent", "no-show", p.noShowFeePercent())
        self._num("reminder", "Remind clients, hours before", "reminder", p.reminderHours())
        page.add(ui.secondary("Preview tomorrow", "run-preview", lambda e: self._preview()))
        page.add(self.preview)

        def saved(x):
            ui.say("Rules saved")
            self.form.getBackCommand().actionPerformed(None)

        page.add(ui.primary("Save rules", "save",
                            lambda e: api.owner().savePolicy(self._edited(), Net.to(saved, ui.fail))))
        layouts.broaden(page)
        ui.relayout(page)

    def _edited(self):
        f = self.f
        return PolicyDto(num(f["step"]), num(f["notice"]), num(f["horizon"]), num(f["hold"]), num(f["cancel"]),
                         num(f["reschedule"]), num(f["deposit"]), num(f["noShow"]), num(f["clientGap"]),
                         num(f["clientPerDay"]), num(f["usableGap"]), self.packing, num(f["reminder"]))

    def _preview(self):
        if self.loaded is None or len(self.serviceId) == 0 or len(self.locationId) == 0:
            return
        day = times.iso(times.addDays(System.currentTimeMillis(), 1))
        api.owner().preview(PreviewRequestDto(self.serviceId, self.locationId, day, self._edited()),
                            Net.to(self._showPreview, ui.fail))

    def _showPreview(self, p):
        self.preview.removeAll()
        self.preview.add(ui.label(lang.tr("{0} bookable starts", str(p.bookable())), "SvHeading"))
        for row in p.rows():
            self.preview.add(ui.label(row.name(), "SvCaption"))
            columns = max(1, min(6, layouts.columns(self.page.getWidth(), 14.0, 8)))
            n = len(row.reasons())
            grid = Container(GridLayout((n + columns - 1) // columns, columns))
            grid.setName("preview-" + str(row.provider()))
            for i, reason in enumerate(row.reasons()):
                clock = times.minuteOfDay(int(p.starts()[i]))
                ok = reason == "OK"
                grid.add(ui.text(clock if ok else clock + "\n" + reasons.say(reason),
                                 "SvSlot" if ok else "SvSlotRefused"))
            self.preview.add(grid)
        ui.relayout(self.page)


def show(previous):
    PolicyForm(previous).form.show()
