"""The provider's home: their day, week or agenda, laid on a grid of hours."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.slate.api import AppointmentDto, BusyDto, CancelDto, ShiftDto
from java.java.lang import System

from slate.client import appointments, times
from slate.live import livechannel
from slate.net import api, session
from slate.ui import lang, layouts, nav, timeline, ui
from slate.ui.menu import Menu

_DAY = "day"
_WEEK = "week"
_AGENDA = "agenda"


def _start(o):
    if isinstance(o, (AppointmentDto, BusyDto, ShiftDto)):
        return o.start()
    return 0


def _items(s, dayFrom, dayTo, agenda):
    out = []
    if not agenda:
        for shift in s.shifts():
            if shift.start() >= dayFrom and shift.start() < dayTo:
                out.append(shift)
        for b in s.busy():
            if b.start() < dayTo and b.end() > dayFrom:
                out.append(b)
    for a in s.appointments():
        if a.start() >= dayFrom and a.start() < dayTo:
            out.append(a)
    # A day holds a handful of entries.
    out.sort(key=_start)
    return out


def _busyWords(b):
    if b.kind() == "TIME_OFF":
        return lang.tr("Time off")
    if b.label() is None or len(b.label()) == 0:
        return lang.tr("Busy in a calendar")
    return b.label()


class ProviderForm(livechannel.Adapter):
    def __init__(self):
        super().__init__()
        self._form = ui.home("Provider")
        self.menu = Menu(self._form, nav.PROVIDER)
        self.timeline = ui.itemList("timeline")
        # The day and the week are a grid that scrolls inside itself, so it takes
        # the list's place rather than a row in it.
        self.grid = Container(BorderLayout())
        self.shell = Container(BorderLayout())
        self.heading = Container(BorderLayout())
        self.title = ui.label("", "SvHeading")
        self.view = _DAY
        self.from_ = times.dayStart(System.currentTimeMillis())

    def form(self):
        return self._form

    def start(self):
        from slate.provider import calendarsform, hoursform, timeoffform
        from slate.ui import settingsform
        from slate.provider import devicesync
        f = self._form
        self.menu.item(FontImage.MATERIAL_TODAY, "Schedule", "schedule", lambda: f.showBack())
        self.menu.item(FontImage.MATERIAL_SCHEDULE, "Working hours", "hours", lambda: hoursform.show(f))
        self.menu.item(FontImage.MATERIAL_BEACH_ACCESS, "Time off", "time-off", lambda: timeoffform.show(f))
        self.menu.item(FontImage.MATERIAL_SYNC, "Calendars", "calendars", lambda: calendarsform.show(f))
        bar = Container(BorderLayout())
        bar.setUIID("SvHomeBar")
        bar.add(BorderLayout.WEST, self.menu.flatButton())
        user = session.user()
        bar.add(BorderLayout.CENTER, ui.label("" if user is None else user.displayName(), "SvTitle"))
        bar.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_SETTINGS, "Settings", "home-settings",
                                           lambda e: settingsform.show(f)))
        top = Container(BoxLayout.y())
        top.add(bar)

        def chosen(value):
            self.view = value
            if self.view == _WEEK:
                self.from_ = times.weekStart(self.from_)
            self._load()

        top.add(ui.choice("view", ["Day", "Week", "Agenda"], [_DAY, _WEEK, _AGENDA], self.view, chosen))
        self.heading.add(BorderLayout.WEST, ui.flat(FontImage.MATERIAL_CHEVRON_LEFT, "Earlier", "earlier",
                                                    lambda e: self._move(-1)))
        self.heading.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_CHEVRON_RIGHT, "Later", "later",
                                                    lambda e: self._move(1)))
        self.title.setName("range")
        self.heading.add(BorderLayout.CENTER, self.title)
        top.add(self.heading)
        self.shell.add(BorderLayout.NORTH, top)
        self.shell.add(BorderLayout.CENTER, self.timeline)
        ui.pull(self.timeline, self._load)
        f.add(self.shell)
        self.menu.install()

        def shown(e):
            livechannel.listen(self)
            devicesync.resume()
            self._load()

        f.addShowListener(shown)

    def scheduleChanged(self, username):
        self._load()

    def appointmentChanged(self, id, state):
        self._load()

    def _days(self):
        return 1 if self.view == _DAY else 7 if self.view == _WEEK else 14

    def _move(self, direction):
        self.from_ = times.addDays(self.from_, direction * self._days())
        self._load()

    def _load(self):
        if self._days() == 1:
            self.title.setText(ui.weekday(self.from_))
        else:
            self.title.setText(times.monthDay(self.from_) + " - "
                               + times.monthDay(times.addDays(self.from_, self._days() - 1)))
        failed = ui.failed(self.timeline, self._load)

        def refused(status, message):
            # What went wrong is said in the list, so the list is what shows.
            if self.grid.getParent() is None or self.grid.getComponentCount() == 0:
                self._centre(self.timeline)
            failed(status, message)

        api.provider().schedule(self.from_, self._days(), Net.to(self._show, refused))

    def _show(self, s):
        if not nav.isHome(self._form):
            return
        agenda = self.view == _AGENDA
        if not agenda:
            self.grid.removeAll()
            self.grid.add(BorderLayout.CENTER, self._grid(s))
            self.grid.add(BorderLayout.SOUTH, timeline.legend())
            self._centre(self.grid)
            return
        self.timeline.removeAll()
        self._centre(self.timeline)
        shown = 0
        for d in range(self._days()):
            dayFrom = times.addDays(self.from_, d)
            dayTo = times.addDays(self.from_, d + 1)
            items = _items(s, dayFrom, dayTo, agenda)
            if len(items) == 0 and agenda:
                continue
            if self._days() > 1:
                self.timeline.add(ui.label(ui.weekday(dayFrom), "SvSection"))
            if len(items) == 0:
                self.timeline.add(ui.text(lang.tr("Not working"), "SvSmall"))
            for o in items:
                self.timeline.add(self._entry(o))
                shown += 1
        if agenda and shown == 0:
            self.timeline.add(ui.empty(FontImage.MATERIAL_EVENT_AVAILABLE, "Nothing booked",
                                       "Appointments show here as clients book them."))
        layouts.broaden(self.timeline)
        ui.relayout(self.timeline)

    def _centre(self, shown):
        """Puts the grid or the list in the middle of the page."""
        other = self.timeline if shown is self.grid else self.grid
        if other.getParent() is not None:
            other.remove()
        if shown.getParent() is None:
            self.shell.add(BorderLayout.CENTER, shown)
        ui.relayout(self.shell)

    def _grid(self, s):
        lanes = []
        for d in range(self._days()):
            dayFrom = times.addDays(self.from_, d)
            lane = timeline.Lane(times.shortDay(dayFrom), dayFrom)
            for o in _items(s, dayFrom, times.addDays(self.from_, d + 1), False):
                lane.add(self._block(o))
            lanes.append(lane)
        t = timeline.Timeline(lanes, self._days() > 1)
        t.setName("timeline-grid")
        return t

    def _block(self, o):
        if isinstance(o, ShiftDto):
            return timeline.Block(timeline.SHIFT, o.start(), o.end(), "", "", None)
        if isinstance(o, BusyDto):
            return timeline.Block(timeline.BUSY, o.start(), o.end(), _busyWords(o), "", None)
        return timeline.Block(timeline.kindOf(o.state()), o.start(), o.end(), o.serviceName(),
                              "" if o.clientName() is None else o.clientName(), lambda: self._booking(o))

    def _entry(self, o):
        if isinstance(o, ShiftDto):
            return ui.row(FontImage.MATERIAL_SCHEDULE, lang.tr("Working"),
                          times.clock(o.start()) + " - " + times.clock(o.end()), None)
        if isinstance(o, BusyDto):
            r = ui.row(FontImage.MATERIAL_BLOCK, _busyWords(o), times.clock(o.start()) + " - " + times.clock(o.end()),
                       None)
            r.setUIID("SvBusyRow")
            return r
        who = "" if o.clientName() is None else o.clientName()
        return ui.tap(ui.row(FontImage.MATERIAL_EVENT, o.serviceName(),
                             times.clock(o.start()) + " - " + times.clock(o.end()) + ui.DOT + who + ui.DOT
                             + appointments.state(o), None),
                      "booking-" + str(o.id()), lambda e: self._booking(o))

    def _booking(self, a):
        f = self._form
        shown = ui.form(a.serviceName(), "Booking")
        ui.back(shown, f)
        page = ui.page()
        page.add(ui.label(ui.weekday(a.start()), "SvTitle"))
        page.add(ui.text(times.clock(a.start()) + " - " + times.clock(a.end()), "SvHeading"))
        page.add(ui.fact("Client", a.clientName()))
        page.add(ui.fact("Where", lang.tr("Online") if a.online() else a.locationName()))
        page.add(ui.fact("State", appointments.state(a)))
        page.add(ui.fact("Payment", appointments.payment(a)))
        if a.note() is not None and len(a.note()) > 0:
            page.add(ui.fact("Note", a.note()))
        if a.state() == appointments.CONFIRMED:
            now = System.currentTimeMillis()
            if now >= a.start():
                page.add(ui.primary("Mark as done", "complete",
                                    lambda e: api.provider().complete(a.id(), Net.to(lambda done: f.showBack(),
                                                                                     ui.fail))))
                page.add(ui.secondary("Did not come", "no-show",
                                      lambda e: api.provider().noShow(a.id(), Net.to(lambda done: f.showBack(),
                                                                                     ui.fail))))

            def given(why):
                api.provider().cancel(a.id(), CancelDto(why), Net.to(lambda done: f.showBack(), ui.fail))

            page.add(ui.danger("Cancel", "cancel",
                               lambda e: ui.reason(shown, "Cancel booking",
                                                   lang.tr("The client is told at once and refunded in full."),
                                                   "Cancel booking", given)))
        layouts.broaden(page)
        shown.add(BorderLayout.CENTER, page)
        shown.show()
