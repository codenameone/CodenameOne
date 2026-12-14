"""The admin's overview: the numbers right now, alerts that lead to work, and
trends over a week or a month. The same on a phone (a column) and in the
console (columns of tiles)."""
from java.com.codename1.appkit import Chart, Net
from java.com.codename1.ui import Button, CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.plaza.api import AdminStatsDto

from plaza.live import livechannel
from plaza.net import api
from plaza.ui import lang, layouts, ui

_TILE_MM = 88.0


class Dashboard(livechannel.Adapter):
    """``places`` has ``flagged()`` and ``reports()``: where the alerts lead."""

    def __init__(self, wide, places):
        super().__init__()
        self._wide = wide
        self._places = places
        self._openReports = 0
        self._alerts = Container(BoxLayout.y())
        self._series = Container(BoxLayout.y())
        self._days = 14
        self._columns = 0
        self._last = None
        self._numbers = ui.stats(6 if wide else 3)
        if wide:
            self._page = Container(BoxLayout.y())
            self._page.setUIID("PzPage")
            self._page.setScrollableY(True)
            self._page.setScrollVisible(False)
        else:
            self._page = ui.page()
            self._page.setSafeArea(False)
        page = self._page
        page.setName("dashboard")
        self._alerts.setName("alerts")
        page.add(self._alerts)
        self._numbers.setName("stats")
        ui.section(page, "Right now")
        page.add(self._numbers)
        ui.section(page, "Trends")
        rng = ui.choice("range", ["7 days", "14 days", "30 days"], ["7", "14", "30"], str(self._days),
                        self._ranged)
        page.add(FlowLayout.encloseIn(rng) if wide else rng)
        self._series.setName("series")
        page.add(self._series)

    def _ranged(self, value):
        self._days = int(value)
        self._loadSeries()

    def page(self):
        return self._page

    def start(self):
        self._fillStats(AdminStatsDto(0, 0, 0, 0, 0, 0))

    def shown(self):
        livechannel.listen(self)
        self.load()
        self._loadSeries()

    def changed(self, type, frame):
        self.load()

    def load(self):
        api.admin().stats(Net.to(self._fillStats, lambda status, message: None))

    def _loadSeries(self):
        asked = self._days

        def found(series):
            if asked == self._days:
                self._fillSeries(series)

        api.admin().statsSeries(asked, Net.to(found, lambda status, message: None))

    def fit(self):
        """The window changed: lay the tiles out in the columns that fit."""
        if self._wide and self._last is not None and self._columns != self._columnCount():
            self._fillSeries(self._last)

    def _columnCount(self):
        if not self._wide:
            return 1
        width = self._page.getWidth() if self._page.getWidth() > 0 else CN.getDisplayWidth() * 3 // 4
        return layouts.columns(width, _TILE_MM, 3)

    def _refresh(self):
        layouts.dress(self._page)
        f = self._page.getComponentForm()
        if f is not None:
            ui.refresh(f)

    def _fillStats(self, stats):
        n = self._numbers
        n.clear()
        n.stat(str(stats.users()), "Users", "statUsers")
        n.stat(str(stats.postsToday()), "Posts today", "postsToday")
        n.stat(str(stats.postsTotal()), "Total posts", "postsTotal")
        n.stat(str(stats.reactionsToday()), "Reactions today", "reactionsToday")
        n.stat(str(stats.openReports()), "Open reports", "openReports")
        n.stat(str(stats.flaggedUsers()), "Flagged accounts", "flagged")
        self._openReports = stats.openReports()
        if self._last is not None:
            self._alertsFor(self._last)
        self._refresh()

    def _alertsFor(self, found):
        self._alerts.removeAll()
        if self._openReports > 0:
            self._alerts.add(_alert(FontImage.MATERIAL_OUTLINED_FLAG,
                                    lang.tr("1 open report") if self._openReports == 1
                                    else lang.tr("{0} open reports", str(self._openReports)),
                                    "alert-reports", self._places.reports))
        if found.flaggedUsers() > 0:
            self._alerts.add(_alert(FontImage.MATERIAL_FLAG,
                                    lang.tr("1 flagged account") if found.flaggedUsers() == 1
                                    else lang.tr("{0} flagged accounts", str(found.flaggedUsers())),
                                    "alert-flagged", self._places.flagged))

    def _fillSeries(self, found):
        self._last = found
        self._alertsFor(found)
        series = self._series
        series.removeAll()
        count = 0 if found.days() is None else found.days().size()
        posts = []
        reactions = []
        joiners = []
        written = reacted = commented = joined = 0
        for i in range(count):
            day = found.days().get(i)
            posts.append(float(day.posts()))
            reactions.append(float(day.reactions()))
            joiners.append(float(day.newUsers()))
            written += day.posts()
            reacted += day.reactions()
            commented += day.comments()
            joined += day.newUsers()
        rates = ui.stats(3)
        rates.stat(str(written), "Posts", "seriesPostsTotal")
        rates.stat(str(commented), "Comments", "seriesComments")
        rates.stat(str(joined), "New accounts", "seriesJoined")
        self._columns = self._columnCount()
        column = []
        if self._columns == 1:
            column.append(series)
        else:
            series.add(rates)
            grid = Container(GridLayout(1, self._columns))
            for i in range(self._columns):
                c = Container(BoxLayout.y())
                column.append(c)
                grid.add(c)
            series.add(grid)
        nxt = 0
        origin = lang.tr("{0} days ago", str(max(1, count - 1)))
        today = lang.tr("Today")
        column[nxt % self._columns].add(_tile("Posts", str(written), "seriesPosts",
                                              lang.tr("{0} comments", str(commented)),
                                              Chart.of("Pz", "chartPosts", posts, origin, today)))
        nxt += 1
        column[nxt % self._columns].add(_tile("Reactions", str(reacted), "seriesReactions",
                                              lang.tr("{0} new accounts", str(joined)),
                                              Chart.of("Pz", "chartReactions", reactions, origin, today)))
        nxt += 1
        column[nxt % self._columns].add(_tile("New accounts", str(joined), "seriesNewUsers",
                                              "People who signed up",
                                              Chart.of("Pz", "chartNewUsers", joiners, origin, today)))
        nxt += 1
        if self._columns == 1:
            series.add(rates)
        hours = 0 if found.byHour() is None else found.byHour().size()
        hourly = []
        for i in range(hours):
            value = found.byHour().get(i)
            hourly.append(0.0 if value is None else float(value))
        column[nxt % self._columns].add(_tile("Posts by hour", None, None, "The busy hours, in UTC",
                                              Chart.of("Pz", "chartHours", hourly, "00:00", "23:00")))
        self._refresh()


def _alert(icon, text, name, go):
    alert = Button("", "PzAlert")
    alert.setShouldLocalize(False)
    alert.setText(text)
    alert.setName(name)
    ui.icon(alert, icon, 3.4)
    alert.addActionListener(lambda e: go())
    return alert


def _box(title):
    box = Container(BoxLayout.y())
    box.setUIID("PzTile")
    box.add(ui.label(title, "PzStatLabel"))
    return box


def _tile(title, value, name, detail, chart):
    tile = _box(title)
    if value is not None:
        total = ui.plain(value, "PzChartValue")
        total.setName(name)
        tile.add(total)
    tile.add(ui.plain(lang.tr(detail), "PzMuted"))
    tile.add(chart)
    return tile
