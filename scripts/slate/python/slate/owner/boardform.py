"""The owner's day board: a lane for every provider."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout
from java.java.lang import System

from slate.client import appointments, times
from slate.live import livechannel
from slate.net import api
from slate.ui import lang, timeline, ui


class BoardForm(livechannel.Adapter):
    def __init__(self, previous):
        super().__init__()
        self.form = ui.form("Day board", "Board")
        self.columns = Container(BorderLayout())
        self.title = ui.label("", "SvHeading")
        self.day = times.dayStart(System.currentTimeMillis())
        ui.back(self.form, previous)
        heading = Container(BorderLayout())
        heading.add(BorderLayout.WEST, ui.flat(FontImage.MATERIAL_CHEVRON_LEFT, "Earlier", "earlier",
                                               lambda e: self._move(-1)))
        heading.add(BorderLayout.CENTER, self.title)
        heading.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_CHEVRON_RIGHT, "Later", "later",
                                               lambda e: self._move(1)))
        # A lane per provider at a readable width. The board scrolls inside
        # itself -- more providers than fit sideways, a long day down -- with
        # the names and the hours staying in view, so nothing around it does.
        self.columns.setName("board")
        self.form.add(BorderLayout.NORTH, heading)
        self.form.add(BorderLayout.CENTER, self.columns)

        def shown(e):
            livechannel.listen(self)
            self.load()

        self.form.addShowListener(shown)

    def scheduleChanged(self, username):
        self.load()

    def _move(self, days):
        self.day = times.addDays(self.day, days)
        self.load()

    def load(self):
        self.title.setText(ui.weekday(self.day))
        api.owner().schedule(times.iso(self.day), Net.to(self._show, ui.fail))

    def _show(self, board):
        self.columns.removeAll()
        if len(board) == 0:
            self.columns.add(ui.empty(FontImage.MATERIAL_PEOPLE, "No providers",
                                      "Add providers and their hours to fill the board."))
            ui.relayout(self.columns)
            return
        lanes = []
        for s in board:
            lane = timeline.Lane(s.displayName(), self.day)
            for shift in s.shifts():
                lane.add(timeline.Block(timeline.SHIFT, shift.start(), shift.end(), "", "", None))
            for b in s.busy():
                lane.add(timeline.Block(timeline.BUSY, b.start(), b.end(), lang.tr("Busy"), "", None))
            for a in s.appointments():
                lane.add(timeline.Block(timeline.kindOf(a.state()), a.start(), a.end(), a.serviceName(),
                                        str(a.clientName()) + ui.DOT + appointments.state(a), None))
            lanes.append(lane)
        grid = timeline.Timeline(lanes, True)
        grid.setName("board-grid")
        self.columns.add(BorderLayout.CENTER, grid)
        self.columns.add(BorderLayout.NORTH, timeline.legend())
        ui.relayout(self.columns)


def show(previous, day=None):
    board = BoardForm(previous)
    if day is not None:
        board.day = times.dayStart(day)
    board.form.show()
