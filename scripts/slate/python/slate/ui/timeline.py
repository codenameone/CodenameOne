"""A day, or a week, as a grid of hours: people or days across, the hours down,
and what happens in them laid on it.

The grid is Codename One's own ``Scheduler``; this class decides what goes in
it. A lane is a column -- one provider on a day, or one day of a week for a
provider -- and holds blocks: the shifts someone works, the time they are busy
elsewhere, and the bookings."""
from java.com.codename1.scheduling import (DefaultScheduleModel, ScheduleItem, ScheduleResource, TimeMath,
                                           WorkCalendar)
from java.com.codename1.ui import CN, Container, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, FlowLayout
from java.com.codename1.ui.scheduler import Scheduler, SchedulerAdapter

from slate.ui import lang

SHIFT = 0
BUSY = 1
BOOKING = 2
DONE = 3
NO_SHOW = 4

_HOUR_MM = 13.0
_GUTTER_MM = 10.0
_HEADER_MM = 9.0
_MIN_LANE_MM = 22.0
_HOUR = 3600000


class Block:
    """What happens in a stretch of a lane."""

    def __init__(self, kind, start, end, title, detail, tap):
        self.kind = kind
        self.start = start
        self.end = end
        self.title = "" if title is None else title
        self.detail = "" if detail is None else detail
        self.tap = tap


class Lane:
    """One column of the grid."""

    def __init__(self, title, dayStart):
        self.title = "" if title is None else title
        self.dayStart = dayStart
        self.blocks = []

    def add(self, b):
        self.blocks.append(b)
        return self

    def bookings(self):
        return len([b for b in self.blocks if booking(b.kind)])


def kindOf(state):
    return DONE if state == "COMPLETED" else NO_SHOW if state == "NO_SHOW" else BOOKING


def booking(kind):
    return kind == BOOKING or kind == DONE or kind == NO_SHOW


def legend():
    """What each color of the grid means."""
    row = Container(FlowLayout())
    row.setUIID("SvLegend")
    keys = [("SvTimelineBooking", "Booked"), ("SvTimelineDone", "Done"), ("SvTimelineNoShow", "No-show"),
            ("SvTimelineBusy", "Busy")]
    for i, key in enumerate(keys):
        swatch = Label(" ", key[0])
        swatch.getAllStyles().setPadding(0, 0, 0, 0)
        swatch.getAllStyles().setMargin(0, 0, 0 if i == 0 else CN.convertToPixels(3.0), CN.convertToPixels(1.0))
        swatch.setPreferredW(CN.convertToPixels(3.0))
        swatch.setPreferredH(CN.convertToPixels(3.0))
        row.add(swatch)
        row.add(Label(lang.tr(key[1]), "SvCaption"))
    return row


class _Opened(SchedulerAdapter):
    def itemOpened(self, s, item):
        block = item.getUserObject()
        if isinstance(block, Block) and block.tap is not None:
            block.tap()


class Timeline(Container):
    def __init__(self, lanes, headers):
        super().__init__(BorderLayout())
        self._lanes = lanes
        self.headers = headers
        self.firstHour = 24
        self.lastHour = 0
        self.setUIID("SvTimeline")
        self._fitHours()
        self._scheduler = Scheduler(self._model())
        # Slate has its own heading, with the range and the two arrows, and the
        # forms decide what is shown: the scheduler is only the grid.
        self._scheduler.setToolbarVisible(False)
        # Moving a booking is the client's to do, inside the business's
        # rescheduling window, so nothing here is dragged.
        self._scheduler.setEditable(False)
        self._scheduler.setOpenOnTap(True)
        # The hours somebody works are bands of their own, drawn from the shifts
        # the server sent; the scheduler's own working week would shade nine to
        # five over them.
        self._scheduler.setWorkCalendar(WorkCalendar.continuous(self._scheduler.getZone()))
        # A little before the first hour, so its label is not cut in half by the
        # header above it.
        self._scheduler.setInitialMinute(max(0, self.firstHour * 60 - 20))
        if lanes:
            first = lanes[0].dayStart
            if not self._days():
                self._scheduler.setView(Scheduler.View.RESOURCE_DAY if len(lanes) > 1 or headers
                                        else Scheduler.View.DAY)
            else:
                # A week that starts on the day it was asked from, whichever day
                # that is.
                self._scheduler.setFirstDayOfWeek(
                    TimeMath.dayOfWeek(TimeMath.epochDay(first, self._scheduler.getZone())))
                self._scheduler.setView(Scheduler.View.WEEK)
            self._scheduler.setDate(first)
        self._scheduler.addSchedulerListener(_Opened())
        self.add(BorderLayout.CENTER, self._scheduler)

    def lanes(self):
        return self._lanes

    def scheduler(self):
        return self._scheduler

    def _model(self):
        """The lanes as a schedule: a resource per lane when they are people on
        one day, and an item per block."""
        model = DefaultScheduleModel()
        people = not self._days() and (len(self._lanes) > 1 or self.headers)
        n = 0
        for l, lane in enumerate(self._lanes):
            resource = None
            if people:
                resource = "lane-" + str(l)
                model.addResource(ScheduleResource(resource, lane.title))
            for b in lane.blocks:
                if b.end <= b.start:
                    continue
                item = ScheduleItem("block-" + str(n), b.title, b.start, b.end)
                n += 1
                item.setResourceId(resource)
                item.setUserObject(b)
                if b.kind == SHIFT:
                    item.setKind(ScheduleItem.Kind.BACKGROUND)
                    item.setUIID("SvTimelineShift")
                elif b.kind == BUSY:
                    # Hatched, so it never reads as a booking that lost its
                    # color.
                    item.setKind(ScheduleItem.Kind.BLOCKED)
                    item.setUIID("SvTimelineBusy")
                else:
                    item.setDetail(None if len(b.detail) == 0 else b.detail)
                    item.setUIID("SvTimelineDone" if b.kind == DONE
                                 else "SvTimelineNoShow" if b.kind == NO_SHOW else "SvTimelineBooking")
                model.addItem(item)
        return model

    def _fitHours(self):
        for lane in self._lanes:
            for b in lane.blocks:
                start = max(0, b.start - lane.dayStart)
                end = min(24 * _HOUR, b.end - lane.dayStart)
                if end <= 0 or start >= 24 * _HOUR:
                    continue
                self.firstHour = min(self.firstHour, int(start // _HOUR))
                self.lastHour = max(self.lastHour, int((end + _HOUR - 1) // _HOUR))
        if self.lastHour <= self.firstHour:
            self.firstHour = 9
            self.lastHour = 18
        while self.lastHour - self.firstHour < 6:
            if self.lastHour < 24:
                self.lastHour += 1
            else:
                self.firstHour -= 1

    def _days(self):
        """Whether the lanes are days rather than people on one day."""
        for lane in self._lanes[1:]:
            if lane.dayStart != self._lanes[0].dayStart:
                return True
        return False

    def calcPreferredSize(self):
        lanesWide = max(1, len(self._lanes)) * CN.convertToPixels(_MIN_LANE_MM)
        return Dimension(CN.convertToPixels(_GUTTER_MM) + lanesWide,
                         CN.convertToPixels(_HEADER_MM) + (self.lastHour - self.firstHour) * CN.convertToPixels(_HOUR_MM))
