"""The console, inside the game: the day at a glance, players, runs flagged
as suspicious, today's sheet and push, and the audit log. Every route is
ADMIN only on the server, which also writes every action to the log; this
screen is only a way to ask."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Component, Container, Label, Tabs, TextArea, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.ledge.api import (AdminActionDto, BroadcastDto, DailySeedDto,
                                                     ResolveDto)
from java.com.codenameone.examples.ledge.levels import LevelPack, Scoring

from ledge.admin.heatview import HeatView
from ledge.net import api
from ledge.play.hud import Hud
from ledge.ui import ui


# tag::ledge-admin[]
def show():
    from ledge.ui import nav
    f = ui.form("Console", "console")
    f.setLayout(BorderLayout())
    f.setScrollable(False)
    ui.back(f, nav.home)
    tabs = Tabs()
    tabs.addTab("Today", _page(overview))
    tabs.addTab("Players", _page(players))
    tabs.addTab("Flags", _page(flags))
    tabs.addTab("Daily", _page(sheet))
    tabs.addTab("Audit", _page(audit))
    tabs.addTab("Deaths", _page(deaths))
    # six tabs do not fit a phone's width as equal cells; let them scroll
    tabs.getTabsContainer().setLayout(BoxLayout.x())
    tabs.getTabsContainer().setScrollableX(True)
    # Tabs follow the platform's placement, which on a desktop is the
    # bottom edge, far from the title; the console keeps them on top.
    tabs.setTabPlacement(Component.TOP)
    f.add(BorderLayout.CENTER, tabs)
    ui.desktopColumn(f)
    f.show()


def _page(filler):
    c = Container(BoxLayout.y())
    c.setScrollableY(True)
    filler(c)
    return c


# ---- deaths ---------------------------------------------------------------------

def deaths(c):
    """Where players die, level by level, from the server's replays of their
    runs: the place a level is too hard shows up as a bright spot."""
    map = Container(BoxLayout.y())
    levels = Container(BoxLayout.x())
    levels.setScrollableX(True)
    for i in range(len(LevelPack.IDS)):
        lid = LevelPack.IDS[i]
        levels.add(ui.secondary(lid, "heat-" + lid, _heater(map, lid)))
    c.add(levels).add(map)
    heat(map, LevelPack.IDS[0])


def _heater(map, lid):
    return lambda e: heat(map, lid)


def heat(map, level):
    def show_heat(h):
        map.removeAll()
        map.add(Label(level + "  " + LevelPack.NAMES[LevelPack.indexOf(level)], "Accent"))
        summary = Label(str(h.deaths()) + " deaths in " + str(h.runs()) + " replayed runs", "Muted")
        summary.setName("heatSummary")
        map.add(summary)
        map.add(HeatView(h))
        map.revalidate()

    api.admin().heatmap(level, Net.to(lambda h: ui.later(lambda: show_heat(h)), ui.failed))


# ---- today ----------------------------------------------------------------------

def overview(c):
    def show_stats(s):
        c.removeAll()
        grid = Container(GridLayout(2, 3))
        grid.add(_stat("Players", s.players())).add(_stat("Active today", s.activeToday())) \
            .add(_stat("Runs today", s.runsToday())).add(_stat("Open flags", s.flagsOpen())) \
            .add(_stat("Purchases", s.purchases())).add(_statText("Top score", Hud.format(s.topScore())))
        c.add(grid)
        c.add(Label("Today's seed " + str(s.dailySeed()), "Muted"))
        c.revalidate()

    api.admin().stats(Net.to(lambda s: ui.later(lambda: show_stats(s)), ui.failed))


def _stat(name, value):
    return _statText(name, str(value))


def _statText(name, value):
    # On a card: BigScore is the result card's dark ink, unreadable on
    # the console's own dark page.
    card = BoxLayout.encloseY(Label(value, "BigScore"), Label(name, "CardText"))
    card.setUIID("Card")
    return card


# ---- players --------------------------------------------------------------------

def players(c):
    q = TextField("", "Search by name or email", 20, TextField.ANY)
    q.setName("adminSearch")
    rows = Container(BoxLayout.y())
    q.setDoneListener(lambda e: search(rows, q.getText()))
    c.add(ui.panel(q, ui.primary("Search", "adminSearchButton", lambda e: search(rows, q.getText()))))
    c.add(rows)
    search(rows, "")


def search(rows, q):
    def fill(lst):
        rows.removeAll()
        for p in lst:
            rows.add(_player(rows, p))
        rows.revalidate()

    api.admin().players(q, Net.to(lambda lst: ui.later(lambda: fill(lst)), ui.failed))


def _player(rows, p):
    row = Container(BoxLayout.y(), "RowMe" if p.flagged() else "Row")
    state = "  (suspended)" if p.suspended() else ""
    row.add(Label(p.displayName() + "  @" + p.username() + state))
    row.add(Label(str(_stars(p.progress())) + " stars  daily " + Hud.format(p.bestDaily())
                  + "  runs " + str(p.runs()), "Muted"))
    actions = Container(GridLayout(1, 4))
    actions.add(_act(rows, p, "WARN", "Warn", 0))
    actions.add(_act(rows, p, "SUSPEND", "7 days", 7))
    actions.add(_act(rows, p, "UNBAN" if p.suspended() else "BAN", "Unban" if p.suspended() else "Ban", 0))
    actions.add(_act(rows, p, "RESET_SCORES", "Reset", 0))
    row.add(actions)
    return row


def _act(rows, p, action, label, days):
    return ui.button(label, "Plain", "act-" + action + "-" + p.username(), lambda e: api.admin().act(
        p.username(), AdminActionDto(action, "From the console", days),
        Net.to(lambda after: ui.later(lambda: search(rows, "")), ui.failed)))


# ---- flags ----------------------------------------------------------------------

def flags(c):
    api.admin().flags(True, Net.to(lambda lst: ui.later(lambda: _fillFlags(c, lst)), ui.failed))


def _fillFlags(c, lst):
    c.removeAll()
    if lst.isEmpty():
        c.add(Label("Nothing to look at.", "Muted"))
    for fl in lst:
        row = Container(BoxLayout.y(), "Row")
        row.add(Label(fl.displayName() + "  " + str(fl.level()) + "  " + Hud.format(fl.score())))
        row.add(SpanLabel("Cleared in " + Scoring.time(fl.ticks()) + ". " + str(fl.reason()), "Muted"))
        both = Container(GridLayout(1, 2))
        both.add(ui.secondary("Keep", "keep-" + str(fl.id()), _resolver(c, fl, "KEEP")))
        both.add(ui.primary("Strike the run", "strike-" + str(fl.id()), _resolver(c, fl, "REMOVE")))
        row.add(both)
        c.add(row)
    c.revalidate()


def _resolver(c, fl, verdict):
    return lambda e: _resolve(c, fl, verdict)


def _resolve(c, fl, verdict):
    api.admin().resolve(fl.id(), ResolveDto(verdict), Net.to(lambda done: ui.later(lambda: flags(c)),
                                                             ui.failed))


# ---- sheet and push -------------------------------------------------------------

def sheet(c):
    seed = TextField("", "Seed for today's sheet", 20, TextField.NUMERIC)
    seed.setName("dailySeed")

    def deal(e):
        try:
            value = int(seed.getText().strip())
        except ValueError:
            ui.toast("A seed is a whole number")
            return
        api.admin().setDaily(DailySeedDto(value), Net.to(
            lambda d: ui.later(lambda: ui.toast("Today's sheet is seed " + str(d.seed()))), ui.failed))

    c.add(ui.panel(ui.label("Today's sheet", "CardTitle"),
                   ui.text("Every player is dealt the same creatures from this seed until midnight UTC.",
                           "CardText"),
                   seed, ui.primary("Deal this sheet", "setDaily", deal)))
    title = TextField("Today's sheet is out", "Title", 30, TextField.ANY)
    body = TextArea("New creatures, same page for everyone. Beat your friends.")
    days = TextField("0", "Only players away this many days (0 = all)", 4, TextField.NUMERIC)
    title.setName("pushTitle")
    body.setName("pushBody")

    def send(e):
        try:
            d = int(days.getText().strip())
        except ValueError:
            d = 0
        api.admin().broadcast(BroadcastDto(None, title.getText(), body.getText(), d, 0, 0),
                              Net.to(lambda sent: ui.later(
                                  lambda: ui.toast("Sent to " + str(sent.targets()) + " players")),
                                  ui.failed))

    c.add(ui.panel(ui.label("Push", "CardTitle"), title, body, days,
                   ui.primary("Send", "sendPush", send)))


# ---- audit ----------------------------------------------------------------------

def audit(c):
    def fill(lst):
        for a in lst:
            c.add(BoxLayout.encloseY(Label(str(a.admin()) + "  " + str(a.action()) + "  " + _nz(a.username())),
                                     Label(_nz(a.reason()), "Muted")))
        c.revalidate()

    api.admin().audit(Net.to(lambda lst: ui.later(lambda: fill(lst)), ui.failed))


def _nz(s):
    return "" if s is None else s


def _stars(progress):
    n = 0
    i = 0
    while progress is not None and i < len(progress):
        d = ord(progress[i]) - ord("0")
        n += d if 0 <= d <= 3 else 0
        i += 1
    return n
# end::ledge-admin[]
