"""The boards: a level, or today's challenge, by a period (all time, this
week, today, friends). The daily board is always today's. Each row is a
replay the server verified, so its time is exact."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, ButtonGroup, Component, Container, FontImage, Label, RadioButton
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.ledge.levels import LevelPack, Scoring

from ledge.net import api
from ledge.play.hud import Hud
from ledge.ui import ui

PERIODS = ["ALL", "WEEK", "TODAY", "FRIENDS"]
PERIOD_LABELS = ["All time", "Week", "Today", "Friends"]


def show():
    from ledge.ui import nav
    f = ui.form("Boards", "boards")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    lst = Container(BoxLayout.y())
    lst.setName("boardRows")
    pick = [1, 0]

    def board(i):
        pick[0] = i
        load(lst, pick[0], pick[1])

    def period(i):
        pick[1] = i
        load(lst, pick[0], pick[1])

    modes = segmented(boardLabels(), 1, board)
    periods = segmented(PERIOD_LABELS, 0, period)
    modes.setScrollableX(True)
    f.add(modes).add(periods).add(lst)
    load(lst, pick[0], pick[1])
    f.show()


def segmented(labels, selected, picked):
    c = Container(BoxLayout(BoxLayout.X_AXIS) if len(labels) > 4 else GridLayout(1, len(labels)))
    g = ButtonGroup()
    for i in range(len(labels)):
        b = RadioButton.createToggle(labels[i], g)
        b.setUIID("TabSelected" if i == selected else "Tab")
        b.addActionListener(_tabClicked(c, i, picked))
        c.add(b)
    g.setSelected(selected)
    return c


def _tabClicked(c, index, picked):
    def clicked(e):
        for k in range(c.getComponentCount()):
            c.getComponentAt(k).setUIID("TabSelected" if k == index else "Tab")
        c.repaint()
        picked(index)
    return clicked


def boardLabels():
    """The boards to pick from: today's challenge, then every level."""
    labels = ["Daily"]
    for i in range(len(LevelPack.IDS)):
        labels.append(LevelPack.IDS[i])
    return labels


def load(lst, board, period):
    from ledge.ui import runs
    lst.removeAll()
    lst.add(Label("Reading the board...", "Muted"))
    lst.revalidate()
    daily = board == 0
    if daily:
        api.runs().daily(Net.to(lambda d: ui.later(lambda: _dailyHeader(lst, d)), ui.failed))
    level = None if daily else LevelPack.IDS[board - 1]
    api.runs().leaderboard(runs.DAILY if daily else level, "TODAY" if daily else PERIODS[period],
                           Net.to(lambda rows: ui.later(lambda: _fill(lst, rows, level)), ui.failed))


def _dailyHeader(lst, d):
    from ledge.ui import nav
    card = Container(BoxLayout.y(), "Card")
    card.add(Label("Daily  " + str(d.date()), "CardTitle"))
    top = "" if d.topName() is None else " by " + d.topName()
    card.add(Label(str(d.players()) + " players  -  top " + Hud.format(d.topScore()) + top, "CardText"))
    card.add(Label("Your best today: " + Hud.format(d.myBest()), "Accent"))
    go = ui.primary("Play level " + str(d.level()), "playDailyFromBoard", lambda e: nav.daily())
    card.add(go)
    lst.addComponent(0, card)
    lst.revalidate()


def _fill(lst, rows, level):
    from ledge.ui import runs
    for i in range(lst.getComponentCount() - 1, -1, -1):
        if isinstance(lst.getComponentAt(i), Label):
            lst.removeComponent(lst.getComponentAt(i))
    if rows.isEmpty():
        lst.add(Label("Nobody yet. Be the first.", "Muted"))
    for r in rows:
        row = Container(BorderLayout(), "RowMe" if r.me() else "Row")
        row.add(BorderLayout.WEST, Label("#" + str(r.rank()), "Rank"))
        row.add(BorderLayout.CENTER, Label(r.displayName()))
        score = Label(Hud.format(r.score()), "Accent")
        time = Label(Scoring.time(r.ticks()), "Muted")
        # Right-aligned, so the digits of every row line up down the board.
        score.getAllStyles().setAlignment(Component.RIGHT)
        time.getAllStyles().setAlignment(Component.RIGHT)
        right = BoxLayout.encloseY(score, time)
        if level is not None:
            who = r.username()
            name = r.displayName()
            watch = ui.button("", "HudButton", "watch-" + who, _ghostAction(level, who, name, True))
            FontImage.setMaterialIcon(watch, FontImage.MATERIAL_PLAY_ARROW, ui.iconMm(3.5))
            race = ui.button("", "HudButton", "race-" + who, _ghostAction(level, who, name, False))
            FontImage.setMaterialIcon(race, FontImage.MATERIAL_DIRECTIONS_RUN, ui.iconMm(3.5))
            right = BoxLayout.encloseX(right, watch, race)
        row.add(BorderLayout.EAST, right)
        lst.add(row)
    lst.revalidate()


def _ghostAction(level, who, name, watching):
    from ledge.ui import runs

    def got(g):
        if watching:
            runs.watch(LevelPack.indexOf(g.level()), g.seed(), g.log(), name)
        else:
            runs.race(g.level(), g.seed(), g.log())

    return lambda e: api.runs().ghost(level, who, Net.to(lambda g: ui.later(lambda: got(g)), ui.failed))
