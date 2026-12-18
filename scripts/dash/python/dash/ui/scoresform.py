"""A level's scores: all time, this week, today, friends and each crew. A row
with a replay opens it."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import ButtonGroup, CN, Container, RadioButton
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout

from dash.net import api
from dash.ui import kit, nav, ui

_BOARDS = ("all", "week", "day", "friends")
_LABELS = ("All time", "Week", "Today", "Friends")


def show(level, back=None):
    f = ui.form("Scores", "scores")
    f.setLayout(BorderLayout())
    ui.back(f, nav.home if back is None else back)
    rows = Container(BoxLayout.y())
    rows.setScrollableY(True)
    tabs = Container(GridLayout(1, len(_BOARDS)))
    group = ButtonGroup()
    for i, board in enumerate(_BOARDS):
        b = RadioButton.createToggle(_LABELS[i], group)
        b.setUIID("BoardTab")
        b.setName("board-" + board)
        b.addActionListener(_loader(f, rows, level, board))
        tabs.add(b)
        if i == 0:
            b.setSelected(True)
    north = BoxLayout.encloseY(tabs)

    def gotCrews(crews):
        def add():
            for c in crews:
                north.add(ui.button(c.name(), "BoardTab", "board-crew-" + c.code(),
                                    _loader(f, rows, level, "crew:" + c.code())))
            f.revalidate()
        ui.later(add)

    api.game().crews(Net.to(gotCrews, lambda s, m: None))
    f.add(BorderLayout.NORTH, north)
    f.add(BorderLayout.CENTER, rows)
    _load(f, rows, level, "all")
    f.show()


def _loader(f, rows, level, board):
    return lambda e: _load(f, rows, level, board)


def _load(f, rows, level, board):
    def got(lst):
        def fill():
            rows.removeAll()
            if lst.isEmpty():
                rows.add(ui.text("No runs on this board yet. Be the first.", "Empty"))
            for s in lst:
                rows.add(_row(f, s))
            f.revalidate()
        ui.later(fill)

    api.game().scores(level, board, 50, Net.to(got, ui.failed))


def _row(f, s):
    from dash.ui import replayform
    b = MultiButton("#" + str(s.rank()) + "  " + s.displayName())
    b.setUIID("LeaderTop" if s.rank() <= 3 else "LeaderRow")
    b.setTextLine2(str(s.score()) + " pts   " + str(s.distance()) + " m   " + str(s.coins()) + " coins")
    b.setEmblem(kit.starsImage(s.stars(), CN.convertToPixels(3.4)))
    b.setName("score-" + str(s.rank()))
    if s.replayId():
        def opened(r):
            ui.later(lambda: replayform.open(r, lambda: f.showBack()))
        b.addActionListener(lambda e: api.game().replay(s.replayId(), Net.to(opened, ui.failed)))
    return b
