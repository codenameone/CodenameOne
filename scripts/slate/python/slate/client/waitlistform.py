"""The waiting list: what the client is waiting for, and asking to join it."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.slate.api import WaitlistRequestDto

from slate import telemetry
from slate.client import times
from slate.net import api
from slate.ui import lang, layouts, ui

_WINDOWS = ["Any time", "Mornings", "Afternoons", "Evenings"]
_WINDOW_KEYS = ["any", "am", "pm", "eve"]
_MINUTES = [(0, 1440), (360, 720), (720, 1020), (1020, 1440)]


class WaitlistForm:
    def __init__(self, previous):
        self.form = ui.form("Waiting list", "Waitlist")
        self.list = ui.itemList("waitlist")
        ui.back(self.form, previous)
        self.form.add(BorderLayout.CENTER, self.list)
        ui.pull(self.list, self.load)
        self.load()

    def load(self):
        api.appointments().waitlist(Net.to(self._show, ui.failed(self.list, self.load)))

    def _show(self, waits):
        self.list.removeAll()
        if len(waits) == 0:
            self.list.add(ui.empty(FontImage.MATERIAL_HOURGLASS_EMPTY, "Not waiting for anything",
                                   "When a day is full, ask to be told if a time frees up."))
        for w in waits:
            detail = w.fromDay() if w.fromDay() == w.toDay() else w.fromDay() + " - " + w.toDay()
            if w.state() == "OFFERED":
                detail = lang.tr("A time you wanted is free")
            self.list.add(ui.row(FontImage.MATERIAL_HOURGLASS_TOP, w.serviceName(), detail,
                                 ui.link("Leave", "leave-" + str(w.id()),
                                         lambda e, w=w: api.appointments().leave(
                                             w.id(), Net.to(lambda left: self.load(), ui.fail)))))
        ui.relayout(self.list)


def show(previous):
    WaitlistForm(previous).form.show()


def join(previous, service, provider, day):
    ask = ui.form("Waiting list", "WaitlistJoin")
    ui.back(ask, previous)
    page = ui.page()
    page.add(ui.text(lang.tr("If a {0} frees up in the week from {1}, you get a message straight away.",
                             service.name(), ui.day(day)), "SvText"))
    window = [0]

    def chosen(key):
        window[0] = _WINDOW_KEYS.index(key)

    page.add(ui.choice("window", _WINDOWS, _WINDOW_KEYS, _WINDOW_KEYS[0], chosen, 2))

    def joined(w):
        telemetry.waitlisted()
        ui.say("You are on the waiting list")
        previous.showBack()

    def submit(e):
        first, last = _MINUTES[window[0]]
        api.appointments().join(WaitlistRequestDto(service.id(), provider, times.iso(day),
                                                    times.iso(times.addDays(day, 6)), first, last),
                                Net.to(joined, ui.fail))

    page.add(ui.primary("Join the waiting list", "join", submit))
    layouts.broaden(page)
    ask.add(BorderLayout.CENTER, page)
    ask.show()
