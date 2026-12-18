"""The client's appointments, coming up and past."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout

from slate.calendar import devicecalendar
from slate.client import appointments, times
from slate.live import livechannel
from slate.net import api
from slate.ui import ui

_COMING = "coming"
_PAST = "past"


class AppointmentsForm(livechannel.Adapter):
    def __init__(self, previous):
        super().__init__()
        self.form = ui.form("My appointments", "Appointments")
        self.list = ui.itemList("appointments")
        self.which = _COMING
        ui.back(self.form, previous)

        def chosen(value):
            self.which = value
            self.load()

        top = ui.choice("which", ["Coming up", "Past"], [_COMING, _PAST], self.which, chosen)
        self.form.add(BorderLayout.NORTH, top)
        self.form.add(BorderLayout.CENTER, self.list)
        ui.pull(self.list, self.load)

        def shown(e):
            livechannel.listen(self)
            self.load()

        self.form.addShowListener(shown)

    def appointmentChanged(self, id, state):
        self.load()

    def load(self):
        if self.which == _COMING:
            api.appointments().upcoming(Net.to(self._show, ui.failed(self.list, self.load)))
        else:
            api.appointments().history(Net.to(self._show, ui.failed(self.list, self.load)))

    def _show(self, items):
        from slate.client import appointmentform
        self.list.removeAll()
        coming = self.which == _COMING
        if len(items) == 0:
            self.list.add(ui.empty(FontImage.MATERIAL_EVENT, "Nothing coming up" if coming else "Nothing yet",
                                   "What you book shows here, a day at a time." if coming
                                   else "Past appointments show here."))
        day = ""
        for a in items:
            thisDay = times.iso(a.start())
            if thisDay != day:
                day = thisDay
                self.list.add(ui.label(ui.weekday(a.start()), "SvSection"))
            detail = times.clock(a.start()) + " - " + times.clock(a.end()) + ui.DOT + appointments.state(a)
            who = appointments.with_(a)
            if len(who) > 0:
                detail = detail + ui.DOT + who
            glyph = FontImage.MATERIAL_EVENT_AVAILABLE if devicecalendar.added(a.id()) else FontImage.MATERIAL_EVENT
            self.list.add(ui.tap(ui.row(glyph, a.serviceName(), detail, None), "appointment-" + str(a.id()),
                                 lambda e, a=a: appointmentform.show(self.form, a)))
        ui.relayout(self.list)


def show(previous):
    AppointmentsForm(previous).form.show()
