"""A technician's day: the route on the map with a numbered pin per stop, and
a sheet over it with what is next, how far through the day they are, and every
job in the order the planner put them.

The one button on the sheet is always the next thing to do -- leave for the
next job, say you have arrived, open the job you are at -- so a technician
with gloves on never hunts for it. The screen listens on the live channel and
is rebuilt when dispatch moves a job or the planner re-optimizes, which is how
a covered absence lands on somebody's phone.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.maps import LatLng
from java.com.codename1.ui import Button, CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.fieldline.api import ClockDto
from java.java.lang import System
from java.java.util import Calendar

from fieldline.field import calendarsync, jobactions, tracker
from fieldline.field.dayring import DayRing
from fieldline.live import livechannel
from fieldline.map import maps
from fieldline.map.mapstage import MapStage
from fieldline.net import api
from fieldline.ui import lang, layouts, ui
from fieldline.ui.menu import Menu

# Where the map starts before the day is known: downtown Portland.
CITY = LatLng(45.5152, -122.6784)


class _Live(livechannel.Adapter):
    def __init__(self, screen):
        self._screen = screen

    def jobChanged(self, id, status):
        # Any job: one that was not ours a moment ago may have become ours.
        from fieldline.ui import nav
        if id is not None and nav.isHome(self._screen._form):
            self._screen.load()

    def workChanged(self):
        from fieldline.ui import nav
        if nav.isHome(self._screen._form):
            self._screen.load()

    def scheduleChanged(self, runId, summary):
        from fieldline.ui import nav
        if nav.isHome(self._screen._form):
            if summary:
                self._screen._stage.chip(summary, FontImage.MATERIAL_AUTO_FIX_HIGH)
            self._screen.load()


class TodayForm:
    def __init__(self):
        self._form = ui.home("Today")
        self._stage = None
        self._markers = []
        self._route = None
        self._day = None

    def form(self):
        return self._form

    def start(self):
        from fieldline.field import assistantform, availabilityform, timeoffform
        from fieldline.ui import nav
        f = self._form
        menu = Menu(f, nav.FIELD)
        menu.item(FontImage.MATERIAL_AUTO_AWESOME, "Field assistant", "assistant",
                  lambda: assistantform.show(f, None))
        menu.item(FontImage.MATERIAL_SCHEDULE, "Working hours", "availability", lambda: availabilityform.show(f))
        menu.item(FontImage.MATERIAL_BEACH_ACCESS, "Time off", "timeOff", lambda: timeoffform.show(f))
        self._stage = MapStage(CITY, maps.CITY_ZOOM, menu.button())
        f.add(self._stage.layers())
        menu.install()
        self._stage.addRound(FontImage.MATERIAL_ROUTE, "fitRoute", self._frame)
        self._stage.addRound(FontImage.MATERIAL_AUTO_AWESOME, "askAssistant", lambda: assistantform.show(f, None))
        self._stage.sheet().peek().add(ui.label("Planning your day...", "FlSheetTitle"))
        livechannel.listenHome(_Live(self))
        f.addShowListener(lambda e: self.load())
        # A window widened past a phone's, or a tablet: the split day.
        layouts.onChange(f, nav.home)
        self.load()

    def load(self):
        api.field().today(Net.to(self._show, ui.fail))

    def _show(self, today):
        from fieldline.ui import nav
        if not nav.isHome(self._form):
            # Also while signing out, with this screen still up: the location
            # must not be watched again.
            return
        self._day = today
        underWay = False
        done = 0
        for job in today.jobs():
            underWay = underWay or job.status() == "EN_ROUTE" or job.status() == "ON_SITE"
            if job.status() == "COMPLETED":
                done += 1
        tracker.start(underWay)
        calendarsync.sync(today.jobs())
        self._drawRoute(today)
        self._fillSheet(today, done)
        self._frame()

    def _drawRoute(self, today):
        from fieldline.field import jobform
        m = self._stage.map
        for marker in self._markers:
            m.removeMarker(marker)
        self._markers = []
        if self._route is not None:
            self._route.remove(m)
            self._route = None
        me = today.me()
        c = color(me)
        line = [LatLng(me.homeLat(), me.homeLng())]
        nxt = next_(today)
        n = 0
        for job in today.jobs():
            n += 1
            at = LatLng(job.lat(), job.lng())
            line.append(at)
            self._markers.append(maps.stop(m, at, str(n), c, job.status() == "COMPLETED", job is nxt, job.title(),
                                           lambda e, jobId=job.id(): jobform.show(self._form, jobId)))
        if len(line) > 1:
            self._route = maps.route(m, line)
        if me.lat() != 0 or me.lng() != 0:
            self._markers.append(maps.person(m, LatLng(me.lat(), me.lng()), me.initials(), c, me.name(), None))

    def _frame(self):
        if self._day is None:
            return
        every = [LatLng(self._day.me().homeLat(), self._day.me().homeLng())]
        for job in self._day.jobs():
            every.append(LatLng(job.lat(), job.lng()))
        self._stage.frame(*every)

    def _fillSheet(self, today, done):
        sheet = self._stage.sheet()
        peek = sheet.peek()
        more = sheet.more()
        sheet.reset()
        top = Container(BorderLayout())
        top.setUIID("FlSheetTop")
        words = Container(BoxLayout.y())
        words.add(ui.text(greeting(today.me().name()), "FlSheetTitle"))
        words.add(ui.label(summary(today), "FlSheetDetail"))
        top.add(BorderLayout.CENTER, words)
        ring = DayRing()
        ring.setName("dayRing")
        ring.set(done, today.jobs().size())
        top.add(BorderLayout.EAST, ring)
        peek.add(top)
        peek.add(clockRow(today, self._show))
        nxt = next_(today)
        if nxt is None:
            empty = today.jobs().isEmpty()
            peek.add(ui.banner(FontImage.MATERIAL_TASK_ALT, "Nothing planned" if empty else "All done for today",
                               "The planner gives you jobs within the hours you set." if empty
                               else "Every job is signed off. Nice work.", "FlBannerIconGood"))
        else:
            peek.add(self._nextCard(nxt))
        stats = ui.stats(3)
        stats.stat(str(today.jobs().size()), "Jobs", "statJobs")
        stats.stat(ui.duration(today.driveMinutes()), "Driving", "statDrive")
        stats.stat(str(today.me().utilizationPct()) + "%", "Booked", "statBooked")
        more.add(stats)
        more.add(ui.label("Your route", "FlSectionTitle"))
        # Not a scroller of its own: the sheet scrolls everything under its
        # handle, and a list scrolling inside that fought it for the drag.
        timeline = Container(BoxLayout.y())
        timeline.setName("timeline")
        n = 0
        for job in today.jobs():
            n += 1
            if job.travelBefore() > 0:
                timeline.add(travel(job.travelBefore()))
            timeline.add(self._stop(n, job, job is nxt))
        more.add(timeline)
        sheet.ready(False)
        ui.relayout(self._form, None)

    def _nextCard(self, job):
        from fieldline.field import jobform
        card = Container(BorderLayout())
        card.setUIID("FlNextCard")
        card.setName("nextJob")
        lines = Container(BoxLayout.y())
        lines.add(ui.label(lang.tr("Next") + ui.DOT + ui.clock(job.plannedStart()) + " - "
                           + ui.clock(job.plannedEnd()), "FlNextWhen"))
        lines.add(ui.label(job.title(), "FlNextTitle"))
        lines.add(ui.label(job.siteName() + ui.DOT + job.address(), "FlNextDetail"))
        chips = Container(FlowLayout())
        chips.add(ui.badge(ui.status(job.status()), ui.statusBadge(job.status())))
        if job.priority() >= 4:
            chips.add(ui.badge("Urgent", "FlBadgeUrgent"))
        chips.add(ui.badge(kind(job.kind()), "FlBadgeKind"))
        lines.add(chips)
        card.add(BorderLayout.CENTER, lines)
        go = ui.primary(action(job.status()), "nextAction", None)
        go.addActionListener(lambda e: jobactions.advance(self._form, job, self.load))
        opened = ui.secondary("Details", "nextOpen", lambda e: jobform.show(self._form, job.id()))
        buttons = Container(BorderLayout())
        buttons.setUIID("FlButtonRow")
        buttons.add(BorderLayout.CENTER, go)
        buttons.add(BorderLayout.EAST, opened)
        card.add(BorderLayout.SOUTH, buttons)
        return card

    def _stop(self, number, job, current):
        from fieldline.field import jobform
        return stopRow(number, job, current, lambda e: jobform.show(self._form, job.id()))


class _TimeColumn(Container):
    # One width for every row, so the cards line up whatever the hour and
    # length say: "12:16 / 2 h" is narrower than "08:00 / 1 h 30".
    def __init__(self):
        super().__init__(BoxLayout.y())

    def calcPreferredSize(self):
        d = super().calcPreferredSize()
        d.setWidth(max(d.getWidth(), CN.convertToPixels(13.0)))
        return d


def stopRow(number, job, current, onClick):
    """One stop of the route: the time, then a card with the number, what and
    where."""
    row = Container(BorderLayout())
    row.setUIID("FlStopCurrent" if current else "FlStop")
    time = _TimeColumn()
    time.setUIID("FlStopTime")
    time.add(ui.label(ui.clock(job.plannedStart()), "FlStopClock"))
    time.add(ui.label(ui.duration(job.durationMinutes()), "FlStopLength"))
    row.add(BorderLayout.WEST, time)
    body = Container(BorderLayout())
    body.setUIID("FlStopCardDone" if job.status() == "COMPLETED" else "FlStopCard")
    badge = Label(str(number), "FlStopNumber")
    body.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(badge))
    lines = Container(BoxLayout.y())
    # Wraps: a title cut to "Quarterly HV" told the technician nothing.
    lines.add(ui.text(job.title(), "FlStopTitle"))
    lines.add(ui.text(job.siteName(), "FlStopDetail"))
    # The status under the words, not beside them: beside them it took a third
    # of a phone's width from the title.
    chips = Container(FlowLayout())
    chips.add(ui.badge(ui.status(job.status()), ui.statusBadge(job.status())))
    lines.add(chips)
    body.add(BorderLayout.CENTER, lines)
    row.add(BorderLayout.CENTER, body)
    return ui.tap(row, "job-" + job.id(), onClick)


def travel(minutes):
    row = Container(BorderLayout())
    row.setUIID("FlTravel")
    rail = Label("", "FlRailDashed")
    row.add(BorderLayout.WEST, rail)
    row.add(BorderLayout.CENTER, ui.chip(lang.tr("{0} drive", ui.duration(minutes)),
                                         FontImage.MATERIAL_DIRECTIONS_CAR))
    return row


def clockRow(today, redraw):
    """Clocking in and out: whether the technician is on the clock, since
    when, and the switch that changes it. Setting off to a job clocks them in
    by itself; the switch is for the start and end of the day. ``redraw(day)``
    redraws a day from a fresh answer."""
    clocked = today.clockedInAt() > 0

    def flipped(on):
        def answered(day):
            ui.say(lang.tr("Clocked in" if on else "Clocked out"))
            redraw(day)

        api.field().clock(ClockDto(on), Net.to(answered, ui.fail))

    row = ui.row(FontImage.MATERIAL_PUNCH_CLOCK, lang.tr("On the clock" if clocked else "Off the clock"),
                 lang.tr("Since {0}", ui.clock(today.clockedInAt())) if clocked
                 else lang.tr("Clock in when your day starts"),
                 ui.toggle("clock", clocked, flipped))
    row.setName("clockRow")
    return row


def next_(today):
    for job in today.jobs():
        if job.status() != "COMPLETED" and job.status() != "CANCELLED":
            return job
    return None


def action(status):
    if status == "EN_ROUTE":
        return "I've arrived"
    if status == "ON_SITE":
        return "Continue job"
    return "Start driving"


def kind(k):
    if k == "INSPECTION":
        return "Inspection"
    if k == "INSTALL":
        return "Install"
    if k == "MAINTENANCE":
        return "Maintenance"
    return "Repair"


def color(tech):
    return parseColor(None if tech is None else tech.color(), 0x2f6fed)


def parseColor(hexText, fallback):
    if hexText is None or len(hexText) < 6:
        return fallback
    h = hexText[1:] if hexText[0] == "#" else hexText
    out = 0
    for ch in h[:6]:
        d = "0123456789abcdef".find(ch.lower())
        if d < 0:
            return fallback
        out = out * 16 + d
    return out


def greeting(name):
    hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    first = "" if name is None else name
    space = first.find(" ")
    if space > 0:
        first = first[:space]
    hello = "Good morning, {0}" if hour < 12 else "Good afternoon, {0}" if hour < 18 else "Good evening, {0}"
    return lang.tr(hello, first)


def summary(today):
    left = 0
    for job in today.jobs():
        if job.status() != "COMPLETED":
            left += 1
    if today.jobs().isEmpty():
        return ui.day(System.currentTimeMillis())
    if not _isToday(today.day()):
        # Nothing left today: the sheet shows the next working day, and says
        # so before anything else.
        return lang.tr("Up next: {0}", ui.weekday(today.day()))
    return lang.count(left, "1 job left", "{0} jobs left") + ui.DOT + lang.tr(
        "{0} on the road", ui.duration(today.driveMinutes()))


def _isToday(dayStart):
    """Whether that day has begun, where the company is, and is not over. Any
    other is still to come. The clocks may change in it."""
    return dayStart <= 0 or dayStart <= System.currentTimeMillis() < dayStart + 90000000
