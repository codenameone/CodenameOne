"""The owner's staffing plan: a week of shifts as a Gantt chart."""
from java.com.codename1.appkit import Net
from java.com.codename1.scheduling import GanttTask, ProjectModel, ScheduleResource, WorkCalendar
from java.com.codename1.ui import CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Gantt, GanttAdapter
from java.java.lang import System
from java.java.time import ZoneId

from slate.client import times
from slate.live import livechannel
from slate.net import api
from slate.ui import lang, ui

_MINUTE = 60000


def _clip(out, shift, start, end):
    f = max(shift.start(), start)
    t = min(shift.end(), end)
    if t > f:
        out.append((f, t))


def _covered(spans):
    """The length of the union of the intervals."""
    total = 0
    end = -(1 << 62)
    for s in sorted(spans, key=lambda x: x[0]):
        if s[1] > end:
            total += s[1] - max(s[0], end)
            end = s[1]
    return total


def _timeOff(shift, busy):
    out = []
    for b in busy:
        if b.kind() == "TIME_OFF":
            _clip(out, shift, b.start(), b.end())
    return out


def _booked(shift, appointments, busy):
    """The booked time inside a shift that isn't time off. A booking's buffers
    count, since the provider can't take anyone else then either; time
    covered twice (overlapping blocks, a booking inside time off) counts once."""
    taken = _timeOff(shift, busy)
    off = _covered(taken)
    for a in appointments:
        if a.state() != "CANCELLED" and a.state() != "EXPIRED":
            _clip(taken, shift, a.blockStart() if a.blockStart() > 0 else a.start(),
                  a.blockEnd() if a.blockEnd() > 0 else a.end())
    return (_covered(taken) - off) // _MINUTE * _MINUTE


def plan(staff):
    # No working hours of its own: each shift's dates are the provider's
    # hours as they were set, nights and weekends included.
    calendar = WorkCalendar.continuous(ZoneId.systemDefault())
    project = ProjectModel(calendar, staff[0].from_())
    for s in staff:
        project.addResource(ScheduleResource(s.username(), s.displayName()).setCapacity(1.0))
        person = GanttTask("p-" + s.username(), s.displayName())
        project.addTask(person)
        n = 0
        for shift in s.shifts():
            if shift.end() <= shift.start():
                continue
            off = _covered(_timeOff(shift, s.busy()))
            open_ = shift.end() - shift.start() - off
            task = GanttTask("s-" + s.username() + "-" + str(n), times.shortDay(shift.start()) + " "
                             + times.clock(shift.start()))
            n += 1
            task.setManuallyScheduled(True)
            task.setDates(shift.start(), shift.end())
            if open_ <= 0:
                task.setName(times.shortDay(shift.start()) + " " + lang.tr("Time off"))
                task.setUIID("SvTimelineBusy")
            else:
                used = min(1.0, _booked(shift, s.appointments(), s.busy()) / float(open_))
                task.setPercentComplete(int(used * 100 + 0.5))
                if used > 0:
                    # An assignment is in units greater than zero; an
                    # empty shift puts no load on anyone.
                    task.assign(s.username(), used)
            project.addTask(person, task)
    project.update()
    return project


class _Listener(GanttAdapter):
    def __init__(self, form):
        super().__init__()
        self.form = form

    def taskChanging(self, g, task, start, end):
        return False

    def taskOpened(self, g, task):
        from slate.owner import boardform
        if not task.isSummary():
            boardform.show(self.form, times.dayStart(task.getStart()))


class StaffingForm(livechannel.Adapter):
    def __init__(self, previous):
        super().__init__()
        self.form = ui.form("Staffing", "Staffing")
        self.body = Container(BorderLayout())
        self.title = ui.label("", "SvHeading")
        self.week = times.weekStart(System.currentTimeMillis())
        ui.back(self.form, previous)
        heading = Container(BorderLayout())
        heading.add(BorderLayout.WEST, ui.flat(FontImage.MATERIAL_CHEVRON_LEFT, "Earlier", "earlier",
                                               lambda e: self._move(-7)))
        heading.add(BorderLayout.CENTER, self.title)
        heading.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_CHEVRON_RIGHT, "Later", "later",
                                               lambda e: self._move(7)))
        self.body.setName("staffing")
        self.form.add(BorderLayout.NORTH, heading)
        self.form.add(BorderLayout.CENTER, self.body)

        def shown(e):
            livechannel.listen(self)
            self.load()

        self.form.addShowListener(shown)

    def scheduleChanged(self, username):
        self.load()

    def _move(self, days):
        self.week = times.addDays(self.week, days)
        self.load()

    def load(self):
        self.title.setText(lang.tr("Week of") + " " + times.monthDay(self.week))
        api.owner().staffing(times.iso(self.week), 7, Net.to(self._show, ui.fail))

    def _show(self, staff):
        self.body.removeAll()
        if len(staff) == 0:
            self.body.add(ui.empty(FontImage.MATERIAL_PEOPLE, "No providers",
                                   "Add providers and their hours to plan the week."))
            ui.relayout(self.body)
            return
        gantt = Gantt(plan(staff))
        gantt.setName("staffing-gantt")
        gantt.setToolbarVisible(False)
        gantt.setDragEdits(False)
        gantt.setShowLinks(False)
        gantt.setLoadVisible(True)
        gantt.setColumns(Gantt.Column.START, Gantt.Column.PROGRESS)
        gantt.setCurrentTime(System.currentTimeMillis())
        gantt.addGanttListener(_Listener(self.form))
        self.body.add(BorderLayout.CENTER, gantt)
        ui.relayout(self.body)
        # Fitting needs the chart's width, which it has once laid out.
        CN.callSerially(lambda: gantt.zoomToFit())


def show(previous):
    StaffingForm(previous).form.show()
