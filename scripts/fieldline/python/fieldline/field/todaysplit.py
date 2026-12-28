"""A technician's day on a tablet: the route and the job at once.

A phone shows the route and opens each job over it. A tablet is held on site,
often in a case on the dashboard or the bench, and has the room for both, so
nothing is ever a screen away:

- On its side: the day down the left -- how far through it the technician is,
  the stops in order, and a map of the route under them -- and the job picked
  from it on the right, its cards in two columns over a bar with the one thing
  to do next.
- Upright: the route across the top, the map beside the stops, and the job
  under it.

The job is jobform's own content, so the checklist, photos, diagnosis and
signature work exactly as on a phone.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.maps import LatLng
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.java.lang import System

from fieldline.field import calendarsync, todayform, tracker
from fieldline.field.dayring import DayRing
from fieldline.live import livechannel
from fieldline.map import maps
from fieldline.net import api
from fieldline.ui import lang, layouts, ui
from fieldline.ui.menu import Menu

_ROUTE_MM = 92.0
_MAP_MM = 48.0
# A job pane at least this wide puts its cards in two columns.
_TWO_COLUMNS_MM = 170.0


class _Picked:
    # The stop last picked, kept across a rebuild when the tablet turns.
    id = None


_picked = _Picked()


def fits():
    """Whether the split day fits: any tablet, and any window as wide as one
    on its side."""
    return CN.isTablet() or layouts.wide()


class _Sized(Container):
    """A container of a fixed width or height, in millimetres; 0 leaves that
    side to the layout."""

    def __init__(self, widthMm, heightMm):
        super().__init__(BorderLayout())
        self._widthMm = widthMm
        self._heightMm = heightMm

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        if self._widthMm > 0:
            size.setWidth(CN.convertToPixels(self._widthMm))
        if self._heightMm > 0:
            size.setHeight(CN.convertToPixels(self._heightMm))
        return size


class _Capped(Container):
    def __init__(self, most):
        super().__init__(BoxLayout.y())
        self._most = most

    def calcPreferredSize(self):
        d = super().calcPreferredSize()
        d.setHeight(min(d.getHeight(), max(0, int(self._most))))
        return d


class _Live(livechannel.Adapter):
    def __init__(self, screen):
        self._screen = screen

    def jobChanged(self, id, status):
        from fieldline.ui import nav
        if nav.isHome(self._screen._form):
            self._screen.load()

    def workChanged(self):
        from fieldline.ui import nav
        if nav.isHome(self._screen._form):
            self._screen.load()

    def scheduleChanged(self, runId, summary):
        from fieldline.ui import nav
        if nav.isHome(self._screen._form):
            if summary:
                ui.say(summary)
            self._screen.load()


class TodaySplit:
    def __init__(self):
        self._form = ui.home("Today")
        self._landscape = layouts.wide()
        self._root = Container(BorderLayout())
        self._header = Container(BoxLayout.y())
        self._stops = Container(BoxLayout.y())
        self._job = Container(BorderLayout())
        self._markers = []
        self._map = None
        self._route = None
        self._day = None
        self._shown = None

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
        bar = Container(BorderLayout())
        bar.setUIID("FlBoardTop")
        bar.setSafeArea(True)
        inner = Container(BorderLayout())
        inner.setUIID("FlBoardBar")
        inner.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(menu.flatButton()))
        title = Container(BoxLayout.y())
        title.add(ui.label("My day", "FlBoardTitle"))
        title.add(ui.label(ui.day(System.currentTimeMillis()), "FlBoardDate"))
        inner.add(BorderLayout.CENTER, title)
        inner.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(
            ui.flat(FontImage.MATERIAL_AUTO_AWESOME, "askAssistant", lambda e: assistantform.show(f, None))))
        bar.add(BorderLayout.CENTER, inner)
        self._map = maps.create(todayform.CITY, maps.CITY_ZOOM)
        mapBox = self._map.asComponent()
        self._stops.setScrollableY(True)
        self._stops.setName("timeline")
        self._header.setUIID("FlSplitHeader")
        self._header.add(ui.label("Planning your day...", "FlSheetTitle"))
        if self._landscape:
            # The stops take their natural height and the map fills what is
            # left, so a short day shows a big map instead of a gap. The stop
            # list scrolls only once it would squeeze the map below _MAP_MM.
            mapHolder = Container(BorderLayout())
            mapHolder.setUIID("FlSplitMap")
            mapHolder.add(BorderLayout.CENTER, mapBox)
            top = _Capped(CN.getDisplayHeight() - CN.convertToPixels(_MAP_MM + 60.0))
            top.setScrollableY(True)
            self._stops.setScrollableY(False)
            top.add(self._stops)
            north = Container(BorderLayout())
            north.add(BorderLayout.NORTH, self._header)
            north.add(BorderLayout.CENTER, top)
            routeSide = _Sized(_ROUTE_MM, 0)
            routeSide.add(BorderLayout.NORTH, north)
            routeSide.add(BorderLayout.CENTER, mapHolder)
            self._root.add(BorderLayout.WEST, routeSide)
        else:
            routeSide = _Sized(0, CN.getDisplayHeight() * 100.0 / CN.convertToPixels(100.0) * 0.4)
            pair = Container(GridLayout(1, 2))
            mapHolder = Container(BorderLayout())
            mapHolder.setUIID("FlSplitMap")
            mapHolder.add(BorderLayout.CENTER, mapBox)
            pair.add(mapHolder).add(self._stops)
            routeSide.add(BorderLayout.NORTH, self._header)
            routeSide.add(BorderLayout.CENTER, pair)
            self._root.add(BorderLayout.NORTH, routeSide)
        routeSide.setUIID("FlSplitRoute")
        routeSide.setName("route")
        self._job.setUIID("FlSplitJob")
        main = Container(BorderLayout())
        main.add(BorderLayout.NORTH, bar)
        main.add(BorderLayout.CENTER, self._root)
        self._root.add(BorderLayout.CENTER, self._job)
        f.add(main)
        menu.install()
        layouts.onChange(f, nav.home)
        livechannel.listenHome(_Live(self))
        f.addShowListener(lambda e: self.load())
        self.load()

    def load(self):
        api.field().today(Net.to(self._fill, ui.fail))

    def _fill(self, today):
        from fieldline.ui import nav
        if not nav.isHome(self._form):
            return
        self._day = today
        underWay = False
        done = 0
        for j in today.jobs():
            underWay = underWay or j.status() == "EN_ROUTE" or j.status() == "ON_SITE"
            if j.status() == "COMPLETED":
                done += 1
        tracker.start(underWay)
        calendarsync.sync(today.jobs())
        self._header.removeAll()
        top = Container(BorderLayout())
        words = Container(BoxLayout.y())
        words.add(ui.text(todayform.greeting(today.me().name()), "FlSheetTitle"))
        words.add(ui.label(todayform.summary(today), "FlSheetDetail"))
        top.add(BorderLayout.CENTER, words)
        ring = DayRing()
        ring.setName("dayRing")
        ring.set(done, today.jobs().size())
        top.add(BorderLayout.EAST, ring)
        self._header.add(top)
        self._header.add(todayform.clockRow(today, self._fill))
        if _picked.id is None or _find(today, _picked.id) is None:
            nxt = todayform.next_(today)
            if nxt is not None:
                _picked.id = nxt.id()
            else:
                _picked.id = None if today.jobs().isEmpty() else today.jobs().get(0).id()
        self._stops.removeAll()
        n = 0
        for j in today.jobs():
            n += 1
            self._stops.add(self._stop(n, j, j.id() == _picked.id))
        if today.jobs().isEmpty():
            self._stops.add(ui.banner(FontImage.MATERIAL_TASK_ALT, "Nothing planned",
                                      "The planner gives you jobs within the hours you set.", "FlBannerIconGood"))
        self._drawRoute(today)
        if _picked.id is None:
            self._shown = None
            self._job.removeAll()
            self._job.add(BorderLayout.CENTER, ui.empty(FontImage.MATERIAL_EVENT_AVAILABLE, "A free day",
                                                        "Jobs the planner gives you show up here."))
        elif _picked.id != self._shown:
            self._open(_picked.id)
        ui.relayout(self._form, None)

    def _open(self, jobId):
        from fieldline.field import jobform
        _picked.id = jobId
        self._shown = jobId
        self._job.removeAll()
        room = CN.getDisplayWidth() - (CN.convertToPixels(_ROUTE_MM) if self._landscape else 0)
        self._job.add(BorderLayout.CENTER, jobform.pane(self._form, jobId, self.load,
                                                        room >= CN.convertToPixels(_TWO_COLUMNS_MM)))
        self._form.revalidate()

    def _pick(self, jobId):
        _picked.id = jobId
        self._fill(self._day)

    def _stop(self, number, j, current):
        row = Container(BorderLayout())
        row.setUIID("FlSplitStopPicked" if current else "FlSplitStop")
        badge = Label(str(number), "FlStopNumber")
        row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(badge))
        lines = Container(BoxLayout.y())
        lines.add(ui.label(j.title(), "FlStopTitle"))
        drive = ui.DOT + lang.tr("{0} drive", ui.duration(j.travelBefore())) if j.travelBefore() > 0 else ""
        lines.add(ui.label(ui.clock(j.plannedStart()) + ui.DOT + j.siteName() + drive, "FlStopDetail"))
        row.add(BorderLayout.CENTER, lines)
        row.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(
            ui.badge(ui.status(j.status()), ui.statusBadge(j.status()))))
        return ui.tap(row, "job-" + j.id(), lambda e: self._pick(j.id()))

    def _drawRoute(self, today):
        m = self._map
        for marker in self._markers:
            m.removeMarker(marker)
        self._markers = []
        if self._route is not None:
            self._route.remove(m)
            self._route = None
        c = todayform.color(today.me())
        line = [LatLng(today.me().homeLat(), today.me().homeLng())]
        n = 0
        for j in today.jobs():
            n += 1
            at = LatLng(j.lat(), j.lng())
            line.append(at)
            self._markers.append(maps.stop(m, at, str(n), c, j.status() == "COMPLETED", j.id() == _picked.id,
                                           j.title(), lambda e, jobId=j.id(): self._pick(jobId)))
        if len(line) > 1:
            self._route = maps.route(m, line)
        me = today.me()
        if me.lat() != 0 or me.lng() != 0:
            self._markers.append(maps.person(m, LatLng(me.lat(), me.lng()), me.initials(), c, me.name(), None))
        maps.show(m, *line)


def _find(today, jobId):
    for j in today.jobs():
        if j.id() == jobId:
            return j
    return None
