"""The console's first screen: what is happening, and what needs a look."""
from java.com.codename1.appkit import Chart, Net
from java.com.codename1.ui import Button, Container, FontImage
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.parley.api import AdminStatsDto

from parley.live import livechannel
from parley.net import api
from parley.ui import lang, ui


class Dashboard:
    def __init__(self, reports, flagged):
        self._reports = reports
        self._flagged = flagged
        self.days = 14
        self._page = ui.page()
        self._page.setSafeArea(False)
        self._page.setName("dashboard")
        self.alerts = Container(BoxLayout.y())
        self.alerts.setName("alerts")
        self._page.add(self.alerts)
        self.numbers = ui.stats(2)
        self.numbers.setName("stats")
        ui.section(self._page, "Right now")
        self._page.add(self.numbers)
        ui.section(self._page, "Trends")

        def ranged(value):
            self.days = int(value)
            self._loadSeries()

        self._page.add(ui.choice("range", ["7 days", "14 days", "30 days"], ["7", "14", "30"],
                                 str(self.days), ranged))
        self.series = Container(BoxLayout.y())
        self.series.setName("series")
        self._page.add(self.series)

    def page(self):
        return self._page

    def start(self):
        self._fillStats(AdminStatsDto(0, 0, 0, 0, 0, 0, 0, 0))

    def shown(self):
        livechannel.listenAdmin(self.changed)
        self.load()
        self._loadSeries()

    def changed(self):
        self.load()

    def load(self):
        api.admin().stats(Net.to(self._fillStats, lambda status, message: None))

    def _loadSeries(self):
        asked = self.days

        def found(series):
            if asked == self.days:
                self._fillSeries(series)

        api.admin().statsSeries(asked, Net.to(found, lambda status, message: None))

    def _refresh(self):
        form = self._page.getComponentForm()
        if form is not None:
            ui.refresh(form)

    def _fillStats(self, stats):
        self.numbers.clear()
        self.numbers.stat(str(stats.messagesToday()), "Messages today", "statMessages")
        self.numbers.stat(str(stats.callsToday()), "Calls today", "statCalls")
        self.numbers.stat(str(stats.users()), "Accounts", "statUsers")
        self.numbers.stat(str(stats.devices()), "Devices", "statDevices")
        self.numbers.stat(str(stats.groups()), "Groups", "statGroups")
        self.numbers.stat(str(stats.bridges()), "Bridges", "statBridges")
        self._refresh()

    def _fillSeries(self, found):
        self.alerts.removeAll()
        if found.openReports() > 0:
            self.alerts.add(_alert(FontImage.MATERIAL_REPORT,
                                   lang.tr("1 report to review") if found.openReports() == 1
                                   else lang.tr("{0} reports to review", str(found.openReports())),
                                   "alert-reports", self._reports))
        if found.flaggedUsers() > 0:
            self.alerts.add(_alert(FontImage.MATERIAL_FLAG,
                                   lang.tr("1 flagged account") if found.flaggedUsers() == 1
                                   else lang.tr("{0} flagged accounts", str(found.flaggedUsers())),
                                   "alert-flagged", self._flagged))
        self.series.removeAll()
        days = found.days()
        count = 0 if days is None else days.size()
        messages = []
        active = []
        sent = 0
        calls = 0
        joined = 0
        peak = 0
        for i in range(count):
            day = days.get(i)
            messages.append(float(day.messages()))
            active.append(float(day.activeUsers()))
            sent += day.messages()
            calls += day.calls()
            joined += day.newUsers()
            peak = max(peak, day.activeUsers())
        start = lang.tr("{0} days ago", str(max(1, count - 1)))
        end = lang.tr("Today")
        self.series.add(_tile("Messages", str(sent), "seriesMessages", lang.tr("{0} calls", str(calls)),
                              Chart.of("Pl", "chartMessages", messages, start, end)))
        self.series.add(_tile("Active people", str(peak), "seriesActive",
                              lang.tr("{0} new accounts", str(joined)),
                              Chart.of("Pl", "chartActive", active, start, end)))
        byHour = found.byHour()
        hourly = []
        for i in range(0 if byHour is None else byHour.size()):
            value = byHour.get(i)
            hourly.append(0.0 if value is None else float(value))
        self.series.add(_tile("Messages by hour", None, None, "The busy hours, in UTC",
                              Chart.of("Pl", "chartHours", hourly, "00:00", "23:00")))
        self.series.add(_shares("By kind of chat", found.byKind()))
        self.series.add(_shares("By platform", found.byPlatform()))
        self._refresh()


def _alert(icon, text, name, go):
    alert = Button("", "PlAlert")
    alert.setShouldLocalize(False)
    alert.setText(text)
    alert.setName(name)
    ui.icon(alert, icon, 3.4)
    alert.addActionListener(lambda e: go())
    return alert


def _box(title):
    box = Container(BoxLayout.y())
    box.setUIID("PlTile")
    box.add(ui.label(title, "PlStatLabel"))
    return box


def _tile(title, value, name, detail, chart):
    tile = _box(title)
    if value is not None:
        total = ui.plain(value, "PlChartValue")
        total.setName(name)
        tile.add(total)
    tile.add(ui.plain(lang.tr(detail), "PlMuted"))
    tile.add(chart)
    return tile


def _shares(title, parts):
    tile = _box(title)
    total = 0
    if parts is not None:
        for part in parts:
            total += part.count()
        for part in parts:
            tile.add(ui.fact(part.name(), str(part.count())))
            tile.add(Chart.Meter("Pl", 0.0 if total == 0 else part.count() / float(total)))
    return tile
