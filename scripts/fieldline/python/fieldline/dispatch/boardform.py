"""The dispatcher's board: the crew's week as a resource timeline, the same
routes as a Gantt chart with the last run as its baseline, and the crew live
on a map. A drag on either plan is checked by the server first and shown with
its consequences; the optimizer re-plans the whole week."""
from java.com.codename1.appkit import Net
from java.com.codename1.maps import LatLng
from java.com.codename1.scheduling import DefaultScheduleModel, GanttTask, ProjectModel, ScheduleItem, \
    ScheduleResource
from java.com.codename1.ui import CN, Component, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.scheduler import Gantt, GanttAdapter, Scheduler, SchedulerAdapter
from java.com.codenameone.examples.fieldline.api import AbsenceDto, JobDto, MoveDto
from java.java.lang import System

from fieldline import telemetry
from fieldline.live import livechannel
from fieldline.map import maps
from fieldline.net import api, session
from fieldline.ui import lang, layouts, ui
from fieldline.ui.bottomsheet import BottomSheet

# The colour the plan's breaks are drawn in.
_BREAK_COLOR = 0xf2b33d
_CREW = "crew"
_GANTT = "gantt"
_MAP = "map"
_UNASSIGNED_ROW = "unassigned"
# The width of the inspector a wide board keeps beside the plan.
_INSPECTOR_MM = 92.0
_LOCKED = ("COMPLETED", "ON_SITE", "EN_ROUTE", "AWAITING_PARTS", "BLOCKED")


class _Live(livechannel.Adapter):
    def __init__(self, board):
        super().__init__()
        self._board = board

    def jobChanged(self, id, status):
        self._board._news()

    def scheduleChanged(self, runId, summary):
        self._board._news()

    def workChanged(self):
        self._board._news()

    def technicianMoved(self, techId, lat, lng):
        b = self._board
        b._live[techId] = (lat, lng, b._asked)
        b._place(techId, lat, lng)


class _Inspector(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        size.setWidth(CN.convertToPixels(_INSPECTOR_MM))
        return size


class _CrewListener(SchedulerAdapter):
    def __init__(self, board):
        super().__init__()
        self._board = board

    def itemOpened(self, s, item):
        if isinstance(item.getUserObject(), JobDto):
            self._board._jobSheet(item.getUserObject())

    def itemChanging(self, s, item, start, end, resourceId):
        if not isinstance(item.getUserObject(), JobDto):
            return False
        to = "" if resourceId == _UNASSIGNED_ROW else resourceId
        self._board._propose(item.getUserObject(), to, start)
        return True


class _GanttListener(GanttAdapter):
    def __init__(self, board):
        super().__init__()
        self._board = board

    def taskOpened(self, g, task):
        if isinstance(task.getUserObject(), JobDto):
            self._board._jobSheet(task.getUserObject())

    def taskChanging(self, g, task, start, end):
        j = task.getUserObject()
        if not isinstance(j, JobDto):
            return False
        return j.status() != "COMPLETED" and j.status() != "ON_SITE"

    def taskChanged(self, g, task):
        j = task.getUserObject()
        if isinstance(j, JobDto):
            self._board._propose(j, j.techId(), task.getStart())


class BoardForm:
    def __init__(self, on=None, newJob=None, reviewTimeOff=None):
        """With no arguments, the phone's board, a screen of its own; with
        ``on``, the console's board on that form. ``newJob`` is what "New
        job" opens and ``reviewTimeOff`` where the inspector's time-off
        notice leads."""
        # Whether this board is the console's: the plan with an inspector
        # docked beside it, where a phone's slides up a sheet over it.
        self._desk = on is not None
        self._form = on if on is not None else ui.home("Board")
        self._newJob = newJob
        self._reviewTimeOff = reviewTimeOff
        self._root = Container(BorderLayout())
        self._inspector = Container(BoxLayout.y())
        self._kpis = Container(GridLayout(1, 5))
        self._banners = Container(BoxLayout.y())
        self._content = Container(BorderLayout())
        self._sheet = BottomSheet()
        self._view = _CREW
        self._board = None
        # Counts the moves that were asked about: only the last one is shown.
        self._moves = 0
        # The job drawn where it was dragged to, not where it is.
        self._proposed = None
        # Counts what was shown in the panel, to tell whether it still is.
        self._panels = 0
        # Counts the requests for the board, and the one whose answer is
        # shown: that of an earlier one is out of date.
        self._asked = 0
        self._answered = 0
        # Where technicians said they are, and how many boards had been asked
        # for by then.
        self._live = {}
        # What the view on the screen was made from, and whether to make it
        # again even if that is the same.
        self._drawn = None
        self._redraw = False
        self._map = None
        self._people = {}
        self._open = []
        self._busy = False
        # Whether news came while it was.
        self._missed = False
        # Whether the inspector shows something picked, not the overview.
        self._shown = False

    def form(self):
        return self._form

    def page(self):
        """The board as the console shows it: everything below the window's
        title."""
        return self._root

    def _viewChoice(self):
        def chosen(v):
            self._view = v
            self._render()

        return ui.choice("boardView", ["Crew", "Gantt", "Map"], [_CREW, _GANTT, _MAP], self._view, chosen)

    def start(self):
        if self._desk:
            self._startDesk()
            return
        from fieldline.dispatch import console, intakeboard, newjobform, timeoffqueueform
        from fieldline.field import assistantform
        from fieldline.ui import nav
        from fieldline.ui.menu import Menu
        f = self._form
        menu = Menu(f, nav.DISPATCH)
        menu.item(FontImage.MATERIAL_ADD_TASK, "New job", "newJob", lambda: newjobform.show(f, self.load))
        menu.item(FontImage.MATERIAL_VIEW_KANBAN, "Intake", "intake", lambda: intakeboard.show(f))
        menu.item(FontImage.MATERIAL_BEACH_ACCESS, "Time-off requests", "timeOffQueue",
                  lambda: timeoffqueueform.show(f, self.load))
        menu.item(FontImage.MATERIAL_HANDYMAN, "Jobs", "jobs", lambda: console.phone(f, "Jobs", console.JOBS))
        menu.item(FontImage.MATERIAL_HISTORY, "Planner runs", "runs", self._runs)
        menu.item(FontImage.MATERIAL_INSERT_CHART, "Staffing", "reports",
                  lambda: console.phone(f, "Staffing", console.REPORTS))
        user = session.user()
        if user is not None and user.admin():
            menu.item(FontImage.MATERIAL_ENGINEERING, "Crew", "crew", lambda: console.phone(f, "Crew", console.CREW))
            menu.item(FontImage.MATERIAL_PUNCH_CLOCK, "Timesheets", "timesheets",
                      lambda: console.phone(f, "Timesheets", console.TIMESHEETS))
            menu.item(FontImage.MATERIAL_PAYMENTS, "Labour rates", "rates",
                      lambda: console.phone(f, "Labour rates", console.RATES))
            menu.item(FontImage.MATERIAL_TUNE, "Company settings", "rules",
                      lambda: console.phone(f, "Company settings", console.RULES))
            menu.item(FontImage.MATERIAL_MANAGE_ACCOUNTS, "Accounts", "accounts",
                      lambda: console.phone(f, "Accounts", console.ACCOUNTS))
        menu.item(FontImage.MATERIAL_AUTO_AWESOME, "Assistant", "assistant", lambda: assistantform.show(f, None))
        top = Container(BoxLayout.y())
        top.setUIID("FlBoardTop")
        top.setSafeArea(True)
        bar = Container(BorderLayout())
        bar.setUIID("FlBoardBar")
        bar.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(menu.flatButton()))
        title = Container(BoxLayout.y())
        title.add(ui.label("Dispatch", "FlBoardTitle"))
        title.add(ui.label(ui.day(System.currentTimeMillis()), "FlBoardDate"))
        bar.add(BorderLayout.CENTER, title)
        # One action in the bar, the one a dispatcher reaches for: a new job
        # and the assistant are in the menu, and a phone has no room for a
        # title between four buttons.
        actions = Container(FlowLayout(Component.RIGHT, Component.CENTER))
        optimize = ui.primary("Optimize", "optimize", lambda e: self._optimize())
        FontImage.setMaterialIcon(optimize, FontImage.MATERIAL_AUTO_FIX_HIGH, 3.4)
        optimize.setUIID("FlOptimize")
        actions.add(optimize)
        bar.add(BorderLayout.EAST, actions)
        top.add(bar)
        self._kpis.setUIID("FlKpis")
        top.add(self._kpis)
        top.add(self._viewChoice())
        top.add(self._banners)
        self._root.add(BorderLayout.NORTH, top)
        self._root.add(BorderLayout.CENTER, self._content)
        self._root.add(BorderLayout.SOUTH, self._sheet)
        self._sheet.setHidden(True)
        f.add(self._root)
        menu.install()

        def changed():
            if console.fits():
                nav.home()
            else:
                self._render()

        layouts.onChange(f, changed)
        self._listen()

    def _startDesk(self):
        # The console's board: the figures, the views and the actions along
        # one header, the plan in the middle and an inspector docked on the
        # right, where what a phone would slide up from the bottom stays in
        # view.
        top = Container(BoxLayout.y())
        top.setUIID("FlDeskTop")
        bar = Container(BorderLayout())
        title = Container(BoxLayout.y())
        title.add(ui.label("Dispatch", "FlBoardTitle"))
        title.add(ui.label(ui.day(System.currentTimeMillis()), "FlBoardDate"))
        bar.add(BorderLayout.WEST, title)
        self._kpis.setUIID("FlDeskKpis")
        bar.add(BorderLayout.CENTER, self._kpis)
        actions = Container(FlowLayout(Component.RIGHT, Component.CENTER))
        add = ui.secondary("New job", "newJob", lambda e: self._newJob())
        FontImage.setMaterialIcon(add, FontImage.MATERIAL_ADD_TASK, 3.2)
        add.setUIID("FlDeskAction")
        optimize = ui.primary("Optimize", "optimize", lambda e: self._optimize())
        FontImage.setMaterialIcon(optimize, FontImage.MATERIAL_AUTO_FIX_HIGH, 3.2)
        optimize.setUIID("FlOptimize")
        actions.add(add).add(optimize)
        bar.add(BorderLayout.EAST, actions)
        top.add(bar)
        views = Container(BorderLayout())
        choice = self._viewChoice()
        segments(choice)
        views.add(BorderLayout.WEST, choice)
        top.add(views)
        side = _Inspector()
        side.setUIID("FlInspector")
        side.setName("inspector")
        self._inspector.setScrollableY(True)
        side.add(BorderLayout.CENTER, self._inspector)
        self._root.add(BorderLayout.NORTH, top)
        self._root.add(BorderLayout.CENTER, self._content)
        self._root.add(BorderLayout.EAST, side)
        self._listen()

    def _listen(self):
        livechannel.listenHome(_Live(self))
        self._content.add(BorderLayout.CENTER, ui.label("Loading the board...", "WlMuted"))
        self.load()

    def load(self):
        self._redraw = True
        self._fetch()

    def _fetch(self):
        self._asked += 1
        mine = self._asked

        def got(b):
            if mine < self._answered:
                return
            self._answered = mine
            # One that came after the question may be newer than the answer.
            older = [techId for techId in self._live if self._live[techId][2] < mine]
            for techId in older:
                del self._live[techId]
            now = _drawn(b)
            same = not self._redraw and now == self._drawn
            self._redraw = False
            self._drawn = now
            old = self._board
            self._board = b
            self._fillKpis(b.kpis())
            self._fillBanners(b)
            if same:
                self._catchUp(old, older)
                ui.relayout(self._form, None)
            else:
                self._render()

        api.dispatch().board(0, 0, Net.to(got, ui.fail))

    def _place(self, techId, lat, lng):
        # Moves a technician on the map, when that is what is showing.
        m = self._people.get(techId)
        if m is not None and self._map is not None and self._board is not None:
            self._map.removeMarker(m)
            t = self._tech(techId)
            if t is not None:
                self._people[techId] = self._person(t, lat, lng)
            else:
                self._people.pop(techId, None)

    def _catchUp(self, old, moved):
        # A position that was sent while the channel was down came with the
        # board. Those in moved were last drawn where the channel said, and not
        # where old did.
        were = {t.id(): (t.lat(), t.lng()) for t in old.technicians()}
        for t in self._board.technicians():
            if t.id() not in self._live and t.lat() != 0 and t.lng() != 0 \
                    and (t.id() in moved or were.get(t.id()) != (t.lat(), t.lng())):
                self._place(t.id(), t.lat(), t.lng())

    def _news(self):
        # Something changed in the field. Often it is nothing the board
        # shows, such as an answer in a checklist, and then the dispatcher's
        # place on it stays.
        from fieldline.ui import nav
        if self._busy:
            self._missed = True
        elif nav.isHome(self._form):
            self._fetch()

    def _applied(self):
        # What the dispatcher asked for is done, and the board is loaded
        # next. The news of it came before the answer.
        self._busy = False
        self._missed = False

    def _done(self):
        # An answer the dispatcher waited for is here, and changed nothing.
        self._busy = False
        if self._missed:
            self._missed = False
            self._news()

    def _fillKpis(self, k):
        self._kpis.removeAll()
        self._kpis.add(_kpi(str(k.scheduled()), "Scheduled", "kpiScheduled", None))
        self._kpis.add(_kpi(str(k.unassigned()), "Unassigned", "kpiUnassigned",
                            "FlKpiWarn" if k.unassigned() > 0 else None))
        self._kpis.add(_kpi(str(k.lateJobs()), "Past SLA", "kpiLate", "FlKpiWarn" if k.lateJobs() > 0 else None))
        self._kpis.add(_kpi(ui.duration(k.driveMinutes()), "Driving", "kpiDrive", None))
        self._kpis.add(_kpi(str(k.utilizationPct()) + "%", "Booked", "kpiBooked", None))

    def _fillBanners(self, b):
        from fieldline.dispatch import timeoffqueueform
        self._banners.removeAll()
        if self._desk:
            if not self._busy and not self._shown:
                self._overview()
            return
        pending = sum(1 for t in b.timeOff() if t.status() == "PENDING")
        if pending > 0:
            row = ui.row(FontImage.MATERIAL_BEACH_ACCESS, lang.tr("Time-off requests"),
                         lang.tr("{0} waiting", str(pending)), ui.badge(lang.tr("Review"), "FlBadgeWarn"))
            row.setUIID("FlBanner")
            self._banners.add(ui.tap(row, "reviewTimeOff", lambda e: timeoffqueueform.show(self._form, self.load)))

    def _render(self):
        if self._board is None:
            return
        self._proposed = None
        self._content.removeAll()
        if self._map is not None and self._view != _MAP:
            self._map = None
            self._people.clear()
            self._open = []
        if self._view == _GANTT:
            self._content.add(BorderLayout.CENTER, self._gantt())
        elif self._view == _MAP:
            self._content.add(BorderLayout.CENTER, self._crewMap())
        else:
            self._content.add(BorderLayout.CENTER, self._crew())
        self._form.revalidate()

    # ---- Crew: resource timeline ---------------------------------------

    def _firstWorkDay(self):
        # The first day of the span with work in it. A board opened on a
        # Sunday or after hours starts on the day the crew next works, where
        # the timeline opens at the start of the morning instead of on an
        # empty now.
        day = self._board.dayStart()
        first = None
        now = System.currentTimeMillis()
        for j in self._board.jobs():
            end = j.plannedEnd() if j.plannedEnd() > 0 else j.windowEnd()
            if j.plannedStart() > 0 and end > now and (first is None or j.plannedStart() < first):
                first = j.plannedStart()
        if first is None or first < self._board.dayEnd():
            return day
        return first

    def _crew(self):
        board = self._board
        model = DefaultScheduleModel()
        model.addResource(ScheduleResource(_UNASSIGNED_ROW, lang.tr("Unassigned"))
                          .setColor(0xe8590c).setDetail(lang.tr("Waiting for a technician")))
        # Each row counts the jobs the timeline shows, not just today's: on a
        # weekend today's count is zero for everyone and says nothing.
        counts = {}
        for j in board.jobs():
            if j.techId() is not None and j.status() != "CANCELLED":
                counts[j.techId()] = counts.get(j.techId(), 0) + 1
        for t in board.technicians():
            model.addResource(ScheduleResource(t.id(), t.name()).setColor(color(t))
                              .setDetail(lang.count(counts.get(t.id(), 0), "1 job", "{0} jobs")).setUserObject(t))
        for j in board.jobs():
            start = j.plannedStart() if j.plannedStart() > 0 else j.windowStart()
            end = j.plannedEnd() if j.plannedEnd() > 0 else start + j.durationMinutes() * 60000
            row = _UNASSIGNED_ROW if not j.techId() else j.techId()
            item = (ScheduleItem(j.id(), j.title(), start, end).setResourceId(row).setDetail(j.siteName())
                    .setUserObject(j).setColor(jobColor(j)))
            # A held job is released on the intake board before it can be
            # placed; the server refuses the move either way.
            item.setMovable(j.status() not in _LOCKED)
            item.setResizable(False)
            model.addItem(item)
        for t in board.timeOff():
            if t.status() != "APPROVED":
                continue
            model.addItem(ScheduleItem("off-" + t.id(), lang.tr("Time off"), t.start(), t.end())
                          .setResourceId(t.techId()).setKind(ScheduleItem.Kind.BLOCKED)
                          .setMovable(False).setResizable(False))
        # The meal breaks the plan placed: hatched like time off, but in the
        # amber of a pause, so a gap between two jobs reads as the break the
        # rules require and not as idle time to fill.
        if board.breaks() is not None:
            for n, b in enumerate(board.breaks()):
                model.addItem(ScheduleItem("break-" + str(n), lang.tr("Break"), b.start(), b.end())
                              .setResourceId(b.techId()).setKind(ScheduleItem.Kind.BLOCKED)
                              .setColor(_BREAK_COLOR).setMovable(False).setResizable(False))
        scheduler = Scheduler(model)
        scheduler.setName("crewBoard")
        scheduler.setViews(Scheduler.View.RESOURCE_TIMELINE, Scheduler.View.RESOURCE_DAY)
        scheduler.setView(Scheduler.View.RESOURCE_TIMELINE)
        scheduler.setTimelineDays(max(1, min(board.days(), 5)))
        scheduler.setDate(self._firstWorkDay())
        scheduler.setInitialMinute(7 * 60)
        scheduler.setSnapMinutes(15)
        scheduler.set24Hours(True)
        scheduler.setEditable(True)
        scheduler.setDragEdits(True)
        scheduler.setOpenOnTap(True)
        scheduler.setCompactToolbar(True)
        scheduler.addSchedulerListener(_CrewListener(self))
        return scheduler

    # ---- Gantt: routes with the last run as baseline -------------------

    def _gantt(self):
        board = self._board
        model = ProjectModel()
        model.setStart(board.dayStart())
        before = {}
        if board.lastRun() is not None and board.lastRun().changes() is not None:
            for c in board.lastRun().changes():
                if c.fromStart() > 0:
                    before[c.jobId()] = c.fromStart()
        routes = {}
        for t in board.technicians():
            model.addResource(ScheduleResource(t.id(), t.name()).setColor(color(t)))
            route = GanttTask("route-" + t.id(), t.name())
            route.setColor(color(t))
            route.setManuallyScheduled(True)
            routes[t.id()] = route
        for t in board.technicians():
            if any(t.id() == j.techId() and j.plannedStart() > 0 for j in board.jobs()):
                model.addTask(routes[t.id()])
        for j in board.jobs():
            route = routes.get(j.techId())
            if route is None or j.plannedStart() <= 0 or not model.contains(route):
                continue
            task = GanttTask(j.id(), j.title())
            task.setManuallyScheduled(True)
            task.setDates(j.plannedStart(), j.plannedEnd())
            task.setColor(jobColor(j))
            task.setPriority(j.priority() * 200)
            task.setPercentComplete(100 if j.status() == "COMPLETED" else 50 if j.status() == "ON_SITE" else 0)
            # Not assigned to the technician as a resource: the chart writes
            # the assignee after every bar, and under a route that already
            # carries the technician's name it repeated it on every job.
            task.setUserObject(j)
            was = before.get(j.id())
            if was is not None:
                task.setBaseline(was, was + j.durationMinutes() * 60000)
            model.addTask(route, task)
            # A route is scheduled manually, so nothing rolls its children up
            # into it: left alone it stays at 0, and the time axis then starts
            # in January 1970 with every bar a sliver at the far end.
            if route.getStart() <= 0 or j.plannedStart() < route.getStart():
                route.setDates(j.plannedStart(), max(route.getEnd(), j.plannedEnd()))
            elif j.plannedEnd() > route.getEnd():
                route.setDates(route.getStart(), j.plannedEnd())
        gantt = Gantt(model)
        gantt.setName("gantt")
        gantt.setEditable(True)
        gantt.setDragEdits(True)
        gantt.setShowBaseline(len(before) > 0)
        gantt.setShowLinks(False)
        gantt.setLoadVisible(False)
        gantt.setTableVisible(layouts.wide())
        gantt.set24Hours(True)
        gantt.addGanttListener(_GanttListener(self))
        # Opens on the first morning with work, as the timeline does: on a
        # weekend "now" is an empty stretch of chart. scrollToDate puts the
        # time a quarter of the way in, about five hours at this zoom: the
        # first job plus three lands its morning at the left edge.
        morning = self._firstWorkDay() + 3 * 60 * 60000
        gantt.scrollToDate(morning)

        # The chart opens at a scale that fits weeks, where a 90-minute job
        # is a sliver. Zooming needs the chart's width, so it waits for the
        # layout; five steps show a working day across a phone.
        def zoom():
            for _ in range(5):
                gantt.zoomIn()
            gantt.scrollToDate(morning)

        CN.callSerially(zoom)
        box = Container(BorderLayout())
        if before:
            box.add(BorderLayout.NORTH, ui.label(lang.tr("Grey bars: where the last run moved jobs from"),
                                                 "FlBoardHint"))
        box.add(BorderLayout.CENTER, gantt)
        return box

    # ---- Map: the crew, live -------------------------------------------

    def _crewMap(self):
        board = self._board
        self._map = maps.create(LatLng(45.5152, -122.6784), maps.CITY_ZOOM)
        self._people.clear()
        self._open = []
        every = []
        for t in board.technicians():
            now = self._live.get(t.id())
            lat = now[0] if now is not None else t.lat() if t.lat() != 0 else t.homeLat()
            lng = now[1] if now is not None else t.lng() if t.lng() != 0 else t.homeLng()
            self._people[t.id()] = self._person(t, lat, lng)
            every.append(LatLng(lat, lng))
        dayEnd = board.dayEnd()
        for j in board.jobs():
            waiting = not j.techId()
            today = 0 < j.plannedStart() < dayEnd
            if not waiting and not today:
                continue
            self._open.append(maps.stop(self._map, LatLng(j.lat(), j.lng()),
                                        "!" if waiting else str(j.sequence() + 1),
                                        0xe8590c if waiting else jobColor(j), j.status() == "COMPLETED", False,
                                        j.title(), lambda e, j=j: self._jobSheet(j)))
        maps.show(self._map, *every)
        legend = Container(FlowLayout())
        legend.setUIID("FlLegend")
        legend.add(ui.chip(lang.tr("Technicians"), FontImage.MATERIAL_PERSON_PIN_CIRCLE))
        legend.add(ui.chip(lang.tr("Unassigned"), FontImage.MATERIAL_ERROR_OUTLINE))
        box = Container(BorderLayout())
        box.add(BorderLayout.CENTER, self._map.asComponent())
        box.add(BorderLayout.SOUTH, legend)
        return box

    def _person(self, t, lat, lng):
        return maps.person(self._map, LatLng(lat, lng), t.initials(), color(t), t.name(),
                           lambda e: self._techSheet(t))

    # ---- Sheets ---------------------------------------------------------

    def _jobSheet(self, j):
        peek = self._panel()
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, ui.label(j.title(), "FlSheetTitle"))
        head.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_CLOSE, "closeSheet", lambda e: self._closeSheet()))
        peek.add(head)
        peek.add(ui.label(j.siteName() + ui.DOT + j.address(), "FlSheetDetail"))
        chips = Container(FlowLayout())
        chips.add(ui.badge(ui.status(j.status()), ui.statusBadge(j.status())))
        chips.add(ui.badge(lang.tr("Priority {0}", str(j.priority())), "FlBadgeUrgent" if j.priority() >= 4 else "FlBadge"))
        for skill in j.skills():
            chips.add(ui.badge(skill, "FlBadgeKind"))
        peek.add(chips)
        if j.plannedStart() > 0:
            peek.add(ui.row(FontImage.MATERIAL_PERSON, j.techName(), ui.when(j.plannedStart()) + " - "
                            + ui.clock(j.plannedEnd()) + ui.DOT
                            + lang.tr("{0} drive before", ui.duration(j.travelBefore())), None))
        peek.add(ui.row(FontImage.MATERIAL_SCHEDULE, lang.tr("Customer window"),
                        ui.when(j.windowStart()) + " - " + ui.clock(j.windowEnd()), None))
        if j.description():
            peek.add(ui.text(j.description(), "FlCardText"))
        self._reveal()

    def _techSheet(self, t):
        peek = self._panel()
        head = Container(BorderLayout())
        head.add(BorderLayout.WEST, ui.avatar(t.name()))
        words = Container(BoxLayout.y())
        words.add(ui.label(t.name(), "FlSheetTitle"))
        words.add(ui.label(_techStatus(t.status()) + ui.DOT
                           + lang.count(t.jobsToday(), "1 job today", "{0} jobs today"), "FlSheetDetail"))
        head.add(BorderLayout.CENTER, words)
        head.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_CLOSE, "closeSheet", lambda e: self._closeSheet()))
        peek.add(head)
        skills = Container(FlowLayout())
        for s in t.skills():
            skills.add(ui.badge(s, "FlBadgeKind"))
        peek.add(skills)

        def absent(e):
            now = System.currentTimeMillis()
            end = self._board.dayEnd()
            self._busy = True

            def covered(run):
                self._applied()
                telemetry.absenceCovered()
                self._showRun(run)
                self.load()

            def failed(status, message):
                self._done()
                ui.fail(status, message)

            api.dispatch().absence(AbsenceDto(t.id(), now, end, "SICK"), Net.to(covered, failed))

        peek.add(ui.danger("Out today: cover their jobs", "markAbsent", absent))
        self._reveal()

    def _panel(self):
        # Where something picked is shown, emptied: the sheet's peek on a
        # phone, the inspector on a wide board.
        self._panels += 1
        self._putBack()
        if self._desk:
            self._inspector.removeAll()
            self._shown = True
            return self._inspector
        self._sheet.reset()
        return self._sheet.peek()

    def _putBack(self):
        # Draws a job that was dragged where it is, once nothing asks about
        # it any more. Later: this may be an event of the view that goes.
        def draw():
            if self._proposed is not None:
                self._render()

        if self._proposed is not None:
            CN.callSerially(draw)

    def _reveal(self):
        if self._desk:
            layouts.dress(self._inspector)
        else:
            self._sheet.setHidden(False)
            self._sheet.ready(True)
        self._form.revalidate()

    def _closeSheet(self):
        self._putBack()
        if self._desk:
            self._shown = False
            self._overview()
            return
        self._sheet.reset()
        self._sheet.setHidden(True)
        self._form.revalidate()

    def _overview(self):
        # The inspector with nothing picked: what wants the dispatcher's
        # attention -- requests waiting, the jobs nobody has, what the
        # planner did last.
        from fieldline.dispatch import runview
        insp = self._inspector
        insp.removeAll()
        board = self._board
        if board is None:
            return
        insp.add(ui.label("Needs attention", "FlInspectorTitle"))
        pending = sum(1 for t in board.timeOff() if t.status() == "PENDING")
        if pending > 0:
            row = ui.row(FontImage.MATERIAL_BEACH_ACCESS, lang.tr("Time-off requests"),
                         lang.tr("{0} waiting", str(pending)), ui.badge(lang.tr("Review"), "FlBadgeWarn"))
            row.setUIID("FlBanner")
            insp.add(ui.tap(row, "reviewTimeOff", lambda e: self._reviewTimeOff()))
        ui.section(insp, "Unassigned")
        waiting = 0
        for j in board.jobs():
            if not j.techId() and j.status() != "CANCELLED":
                waiting += 1
                # Where and when, then why the planner left it: the one thing
                # to fix before it can go. The reason alone left several "No
                # cooling on 4th floor" rows that could not be told apart.
                where = j.siteName() + ui.DOT + ui.when(j.windowStart())
                why = where + "\n" + lang.tr(j.unassignedReason()) if j.unassignedReason() else where
                insp.add(ui.tap(ui.row(FontImage.MATERIAL_ERROR_OUTLINE, j.title(), why, None), "waiting-" + j.id(),
                                lambda e, j=j: self._jobSheet(j)))
        if waiting == 0:
            insp.add(ui.label("Every job has a technician", "WlMuted"))
        if board.lastRun() is not None:
            ui.section(insp, "Last planner run")
            insp.add(runview.card(self._form, board.lastRun()))
        insp.add(ui.text("Pick a job or a technician on the plan to see it here; drag "
                         "a job to propose a move.", "FlInspectorHint"))
        layouts.dress(insp)
        ui.relayout(self._form, None)

    # ---- Moves and the optimizer ---------------------------------------

    def _propose(self, j, techId, start):
        # A drag on either view: checked by the server without changing
        # anything, then shown with its consequences for the dispatcher to
        # apply or put back.
        self._busy = True
        # Another that was dragged before goes back with the sheet that asked
        # about it, and takes this one along.
        alone = self._proposed is None or self._proposed == j.id()
        self._proposed = j.id()
        self._moves += 1
        mine = self._moves

        def checked(check):
            if mine != self._moves:
                return
            self._done()
            there = self._proposed
            if alone:
                self._proposed = None
            self._moveSheet(j, techId, start, check)
            if alone:
                self._proposed = there

        def failed(status, message):
            if mine != self._moves:
                return
            self._done()
            ui.fail(status, message)
            self._render()

        api.dispatch().move(MoveDto(j.id(), techId, start, False), Net.to(checked, failed))

    def _moveSheet(self, j, techId, start, check):
        peek = self._panel()
        head = Container(BorderLayout())
        icon = Label("", "FlMoveOk" if check.ok() else "FlMoveBad")
        ui.icon(icon, FontImage.MATERIAL_CHECK_CIRCLE if check.ok() else FontImage.MATERIAL_BLOCK, 4.5)
        head.add(BorderLayout.WEST, icon)
        words = Container(BoxLayout.y())
        words.add(ui.label(lang.tr("Move {0}?", j.title()) if check.ok() else lang.tr("{0} cannot go there", j.title()),
                           "FlSheetTitle"))
        words.add(ui.text(check.message(), "FlSheetDetail"))
        head.add(BorderLayout.CENTER, words)
        peek.add(head)
        if check.warnings() is not None:
            for w in check.warnings():
                row = ui.row(FontImage.MATERIAL_WARNING_AMBER, w, None, None)
                row.setUIID("FlWarningRow")
                peek.add(row)
        buttons = Container(GridLayout(1, 2 if check.ok() else 1))

        def back(e):
            self._closeSheet()
            self._render()

        buttons.add(ui.secondary("Put it back", "undoMove", back))
        if check.ok():
            def apply(e):
                self._busy = True
                mine = self._moves
                asking = self._panels

                def moved(done):
                    # Another may have been dragged meanwhile, and is asked
                    # about by now or is still being checked.
                    other = None if mine == self._moves else self._proposed
                    if mine == self._moves:
                        self._applied()
                    telemetry.jobMoved(True)
                    if asking == self._panels:
                        self._proposed = None
                        self._closeSheet()
                    self._proposed = other
                    ui.say(lang.tr("{0} moved", j.title()))
                    self.load()

                def failed(status, message):
                    if mine == self._moves:
                        self._done()
                    ui.fail(status, message)

                api.dispatch().move(MoveDto(j.id(), techId, start, True), Net.to(moved, failed))

            buttons.add(ui.primary("Apply", "applyMove", apply))
        peek.add(buttons)
        self._reveal()

    def _optimize(self):
        if self._busy:
            return
        self._busy = True
        self._panel().add(ui.row(FontImage.MATERIAL_AUTO_FIX_HIGH, "Optimizing the week...",
                                 "Adaptive search over every route, window and skill", None))
        self._reveal()

        def done(run):
            self._applied()
            telemetry.optimized()
            self._showRun(run)
            self.load()

        def failed(status, message):
            self._done()
            self._closeSheet()
            ui.fail(status, message)

        api.dispatch().optimize(Net.to(done, failed))

    def _showRun(self, run):
        from fieldline.dispatch import runview
        peek = self._panel()
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, runview.card(self._form, run))
        peek.add(head)
        peek.add(ui.secondary("Done", "closeRun", lambda e: self._closeSheet()))
        self._reveal()

    def _runs(self):
        from fieldline.dispatch import runform, runview

        def got(lst):
            screen = ui.form("Planner runs", "Runs")
            ui.back(screen, self._form)
            p = ui.page()
            if lst.isEmpty():
                p.add(ui.empty(FontImage.MATERIAL_HISTORY, "No runs yet", "Every optimization and re-plan is kept here."))
            for r in lst:
                p.add(ui.tap(ui.row(FontImage.MATERIAL_AUTO_FIX_HIGH, runview.kind(r.kind()),
                                    ui.when(r.at()) + ui.DOT + r.summary(), None), "run-" + r.id(),
                             lambda e, r=r: runform.show(screen, r)))
            screen.add(BorderLayout.CENTER, p)
            screen.show()

        api.dispatch().runs(Net.to(got, ui.fail))

    def _tech(self, techId):
        for t in self._board.technicians():
            if t.id() == techId:
                return t
        return None


def _drawn(b):
    # What the views draw of a board. Where a technician is moves by itself,
    # see _catchUp.
    out = [b.dayStart(), b.days()]
    for t in b.technicians():
        out += [t.id(), t.name(), t.color(), t.status(), ",".join(t.skills()), t.jobsToday(), t.utilizationPct()]
    for j in b.jobs():
        out += [j.id(), j.title(), j.kind(), j.status(), j.siteName(), j.techId(), j.territory(),
                j.unassignedReason(), j.priority(), j.durationMinutes(), j.windowStart(), j.windowEnd(),
                j.plannedStart(), j.plannedEnd(), j.travelBefore(), j.sequence(), j.actualStart(), j.actualEnd(),
                j.dueAt()]
    for t in b.timeOff():
        out += [t.id(), t.techId(), t.techName(), t.start(), t.end(), t.reason(), t.status()]
    for t in b.breaks() or []:
        out += [t.techId(), t.start(), t.end()]
    if b.lastRun() is not None:
        # The bars of where the jobs were before it.
        out += [b.lastRun().id(), b.lastRun().summary()]
    return out


def _kpi(value, caption, name, accent):
    box = Container(BoxLayout.y())
    box.setUIID("FlKpi" if accent is None else accent)
    v = ui.label(value, "FlKpiValue")
    v.setName(name)
    box.add(v)
    box.add(ui.label(caption, "FlKpiCaption"))
    return box


def segments(choice):
    """Gives a row of ui.choice the app's own segments, which the console
    does not dress: a desktop theme's tabs are drawn at a phone's size."""
    choice.setUIID("FlViewSegments")
    for i in range(choice.getComponentCount()):
        choice.getComponentAt(i).setUIID("FlViewSegment")


def _techStatus(status):
    if status == "OFF":
        return lang.tr("Off today")
    if status == "EN_ROUTE":
        return lang.tr("Driving")
    if status == "ON_SITE":
        return lang.tr("On site")
    return lang.tr("Available")


def color(t):
    from fieldline.field import todayform
    return todayform.parseColor(t.color(), 0x2f6fed)


def jobColor(j):
    if j.status() == "COMPLETED":
        return 0x8a94a3
    if not j.techId():
        return 0xe8590c
    if j.priority() >= 4:
        return 0xd6336c
    if j.kind() == "INSPECTION":
        return 0x0c8599
    if j.kind() == "MAINTENANCE":
        return 0x5f3dc4
    if j.kind() == "INSTALL":
        return 0x2b8a3e
    return 0x1c7ed6
