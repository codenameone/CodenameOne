"""The console's overview: the numbers right now, then charts of the last
days read from the game's own records."""
from java.com.codename1.appkit import Net
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import CN, Container, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.java.util import Date

from skirmish import appconfig
from skirmish.admin import desk
from skirmish.net import api
from skirmish.ui import ui

_RANGES = ["Last 7 days", "Last 14 days", "Last 30 days", "Last 90 days"]
_RANGE_DAYS = [7, 14, 30, 90]
_DAY = 24 * 60 * 60 * 1000


class ReportsTab:
    def __init__(self):
        self._page = desk.page()
        self._now = Container(BoxLayout.y())
        self._trends = Container(BoxLayout.y())
        self._range = 2
        p = self._page
        p.setName("reports")
        p.add(desk.section("Right now"))
        p.add(self._now)
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, desk.section("Trends"))
        head.add(BorderLayout.EAST, desk.choice("reportRange", _RANGES, self._range, self._pick))
        p.add(head)
        p.add(self._trends)

    def _pick(self, i):
        self._range = i
        self._loadTrends()

    def page(self):
        return self._page

    def refresh(self):
        api.admin().stats(Net.to(lambda s: ui.later(lambda: self._showNow(s)), ui.failed))
        self._loadTrends()

    def _loadTrends(self):
        asked = self._range

        def got(r):
            def show():
                if asked == self._range:
                    self._showTrends(r)
            ui.later(show)

        api.admin().reports(_RANGE_DAYS[asked], Net.to(got, ui.failed))

    def _showNow(self, s):
        now = self._now
        now.removeAll()
        columns = 4 if desk.wide() else 2
        now.add(desk.cards(columns,
                           desk.card("Players", str(s.players()), str(s.online()) + " online"),
                           desk.card("Live matches", str(s.liveMatches()), str(s.matchesToday()) + " today"),
                           desk.card("Open flags", str(s.openFlags()), str(s.suspended()) + " suspended"),
                           desk.card("Sales today", str(s.purchasesToday()), str(s.gemsSoldToday()) + " gems")))
        self._page.revalidate()

    def _showTrends(self, r):
        trends = self._trends
        trends.removeAll()
        days = r.active().size()
        fmt = SimpleDateFormat("MMM d")
        labels = [fmt.format(Date(r.firstDay() + i * _DAY)) for i in range(days)]
        charts = Container(GridLayout(2 if desk.wide() else 1))
        charts.add(_titled("Daily players", "Played a battle that day, and accounts created",
                           desk.line("chartPlayers", ["Played", "Joined"], [list(r.active()), list(r.joined())],
                                     labels)))
        charts.add(_titled("Battles", "Finished battles a day",
                           desk.line("chartBattles", ["Battles"], [list(r.battles())], labels)))
        charts.add(_titled("Funnel", "Every player so far, by how far they got", _bars("chartFunnel", r.funnel())))
        charts.add(_titled("Gems sold", "Through the store, a day",
                           desk.line("chartGems", ["Gems"], [list(r.gems())], labels)))
        charts.add(_titled("Trophy ladder", "Players in each trophy band", _bars("chartTrophies", r.trophies())))
        back = desk.panel()
        back.add(Label("Retention", "DeskPanelTitle"))
        back.add(Label("Seen again at least this long after joining", "DeskHelp"))
        cards = [desk.card(d.name(), str(d.count()) + "%", None) for d in r.retention()]
        if not cards:
            back.add(desk.empty("No players yet."))
        else:
            columns = len(cards) if desk.wide() else min(2, len(cards))
            back.add(desk.cards(columns, *cards))
        charts.add(back)
        trends.add(charts)
        trends.add(desk.help("Read from the game's own records: accounts, battles and purchases. What players "
                             "do inside the app (screens, sessions, shared invites, opened pushes) is reported to "
                             "Codename One analytics."))
        trends.add(desk.actions(desk.button("Open Codename One analytics", "openAnalytics",
                                            lambda e: CN.execute(appconfig.ANALYTICS_CONSOLE))))
        self._page.revalidate()


def _bars(name, counts):
    return desk.bars(name, [c.name() for c in counts], [c.count() for c in counts])


def _titled(title, detail, chart):
    c = desk.panel()
    c.add(Label(title, "DeskPanelTitle"))
    c.add(Label(detail, "DeskHelp"))
    c.add(chart)
    return c
