"""The boards: a mode (cash game, trainer, daily table, royale) by a period (all time,
this week, today, friends). The daily board is always today's."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import ButtonGroup, Container, Label, RadioButton
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout

from tells.net import api
from tells.play import table as tb
from tells.play import hud
from tells.ui import ui

MODE_LABELS = ["Cash", "Trainer", "Daily", "Royale"]
PERIODS = ["ALL", "WEEK", "TODAY", "FRIENDS"]
PERIOD_LABELS = ["All time", "Week", "Today", "Friends"]


def show():
    from tells.ui import nav
    f = ui.form("Boards", "boards")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    lst = Container(BoxLayout.y())
    lst.setName("boardRows")
    pick = [tb.SOLO, 0]

    def mode(i):
        pick[0] = i
        load(lst, pick[0], pick[1])

    def period(i):
        pick[1] = i
        load(lst, pick[0], pick[1])

    modes = segmented(MODE_LABELS, mode)
    periods = segmented(PERIOD_LABELS, period)
    f.add(modes).add(periods).add(lst)
    load(lst, pick[0], pick[1])
    f.show()


def segmented(labels, picked):
    c = Container(GridLayout(1, len(labels)))
    g = ButtonGroup()
    for i in range(len(labels)):
        b = RadioButton.createToggle(labels[i], g)
        b.setUIID("TabSelected" if i == 0 else "Tab")
        b.addActionListener(_tabClicked(c, i, picked))
        c.add(b)
    g.setSelected(0)
    return c


def _tabClicked(c, index, picked):
    def clicked(e):
        for k in range(c.getComponentCount()):
            c.getComponentAt(k).setUIID("TabSelected" if k == index else "Tab")
        c.repaint()
        picked(index)
    return clicked


def load(lst, mode, period):
    from tells.ui import runs
    lst.removeAll()
    lst.add(Label("Reading the board...", "Muted"))
    lst.revalidate()
    if mode == tb.DAILY:
        api.runs().daily(Net.to(lambda d: ui.later(lambda: _dailyHeader(lst, d)), ui.failed))
    api.runs().leaderboard(runs.modeName(mode), "TODAY" if mode == tb.DAILY else PERIODS[period],
                           Net.to(lambda rows: ui.later(lambda: _fill(lst, rows)), ui.failed))


def _dailyHeader(lst, d):
    from tells.ui import nav
    card = Container(BoxLayout.y(), "Card")
    card.add(Label("Daily table, " + d.date(), "CardTitle"))
    card.add(Label(str(d.players()) + " players  -  top " + hud.format(d.topScore())
                   + ("" if d.topName() is None else " by " + d.topName()), "CardText"))
    card.add(Label("Your best today: " + hud.format(d.myBest()), "Accent"))
    card.add(ui.primary("Play today's table", "playDailyFromBoard", lambda e: nav.daily()))
    lst.addComponent(0, card)
    lst.revalidate()


def _fill(lst, rows):
    for i in range(lst.getComponentCount() - 1, -1, -1):
        if isinstance(lst.getComponentAt(i), Label):
            lst.removeComponent(lst.getComponentAt(i))
    if rows.isEmpty():
        lst.add(Label("Nobody yet. Be the first.", "Muted"))
    for r in rows:
        row = Container(BorderLayout(), "RowMe" if r.me() else "Row")
        row.add(BorderLayout.WEST, Label("#" + str(r.rank()), "Rank"))
        row.add(BorderLayout.CENTER, Label(r.displayName()))
        row.add(BorderLayout.EAST, Label(hud.format(r.score()), "Accent"))
        lst.add(row)
    lst.revalidate()
