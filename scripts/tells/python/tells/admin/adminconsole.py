"""The console, inside the game: the day at a glance, players, runs flagged
as suspicious, the daily table and push, and the audit log. Every route is
ADMIN only on the server, which also writes every action to the log; this
screen is only a way to ask."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Container, Label, TextArea, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.tells.api import (AdminActionDto, BroadcastDto, DailySeedDto,
                                                        ResolveDto)

from tells.net import api
from tells.play import hud
from tells.ui import ui


# tag::tells-admin[]
def show():
    from tells.ui import nav
    f = ui.form("Console", "console")
    f.setLayout(BorderLayout())
    f.setScrollable(False)
    ui.back(f, nav.home)
    ui.desktopColumn(f)
    from tells.ui import leaderboardform
    # A segmented row like the boards' filters, not Tabs: the platform's
    # floating tab bar ignored the theme and cut every label short.
    names = ["Today", "Players", "Flags", "Daily", "Audit"]
    fillers = [overview, players, flags, daily, audit]
    body = Container(BorderLayout())
    body.add(BorderLayout.CENTER, _page(fillers[0]))

    def picked(i):
        body.removeAll()
        body.add(BorderLayout.CENTER, _page(fillers[i]))
        body.revalidate()

    pick = leaderboardform.segmented(names, picked)
    for i in range(len(names)):
        pick.getComponentAt(i).setName("consoleTab-" + names[i])
    f.add(BorderLayout.NORTH, pick)
    f.add(BorderLayout.CENTER, body)
    f.show()


def _page(filler):
    c = Container(BoxLayout.y(), "ConsolePage")
    c.setScrollableY(True)
    filler(c)
    return c


# ---- today ----------------------------------------------------------------------

def overview(c):
    def show_stats(s):
        c.removeAll()
        grid = Container(GridLayout(3, 2))
        grid.add(_stat("Players", s.players())).add(_stat("Active today", s.activeToday())) \
            .add(_stat("Sessions today", s.runsToday())).add(_stat("Open flags", s.flagsOpen())) \
            .add(_stat("Purchases", s.purchases())).add(_statText("Top score", hud.format(s.topScore())))
        c.add(grid)
        c.revalidate()

    api.admin().stats(Net.to(lambda s: ui.later(lambda: show_stats(s)), ui.failed))


def _stat(name, value):
    return _statText(name, str(value))


def _statText(name, value):
    return BoxLayout.encloseY(Label(value, "StatScore"), Label(name, "Muted"))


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
    row.add(Label("solo " + hud.format(p.bestSolo()) + "  trainer " + hud.format(p.bestTrainer())
                  + "  daily " + hud.format(p.bestDaily()) + "  runs " + str(p.runs()), "Muted"))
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
        row.add(Label(fl.displayName() + "  " + str(fl.mode()) + "  " + hud.format(fl.score())))
        row.add(SpanLabel(str(fl.hands()) + " hands in " + str(fl.seconds()) + " s. " + str(fl.reason()), "Muted"))
        both = Container(GridLayout(1, 2))
        both.add(ui.secondary("Keep", "keep-" + str(fl.id()), _resolver(c, fl, "KEEP")))
        both.add(ui.primary("Strike it", "strike-" + str(fl.id()), _resolver(c, fl, "REMOVE")))
        row.add(both)
        c.add(row)
    c.revalidate()


def _resolver(c, fl, verdict):
    return lambda e: _resolve(c, fl, verdict)


def _resolve(c, fl, verdict):
    api.admin().resolve(fl.id(), ResolveDto(verdict), Net.to(lambda done: ui.later(lambda: flags(c)),
                                                             ui.failed))


# ---- daily table and push -------------------------------------------------------------

def daily(c):
    seed = TextField("", "Seed for today's deck", 20, TextField.NUMERIC)
    seed.setName("dailySeed")

    def deal(e):
        try:
            value = int(seed.getText().strip())
        except ValueError:
            ui.toast("A seed is a whole number")
            return
        api.admin().setDaily(DailySeedDto(value), Net.to(
            lambda d: ui.later(lambda: ui.toast("Today's deck is seed " + str(d.seed()))), ui.failed))

    c.add(ui.panel(ui.label("Today's daily table", "CardTitle"),
                   ui.text("Every player is dealt the same cards from this seed until midnight UTC.",
                           "CardText"),
                   seed, ui.primary("Deal this deck", "setDaily", deal)))
    title = TextField("Today's daily table is open", "Title", 30, TextField.ANY)
    body = TextArea("Everyone gets the same cards today. Beat your friends.")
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
# end::tells-admin[]
