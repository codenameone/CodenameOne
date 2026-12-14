"""The owner's home: the numbers for the business, and a way into everything."""
import math

from java.com.codename1.appkit import Chart, Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from slate.live import livechannel
from slate.net import api
from slate.ui import lang, layouts, nav, ui
from slate.ui.menu import Menu


def trend(days):
    half = len(days) // 2
    before = 0.0
    after = 0.0
    for i in range(half * 2):
        v = days[len(days) - half * 2 + i]
        if i < half:
            before += v
        else:
            after += v
    if before <= 0:
        return None
    change = int(math.floor((after - before) * 100 / before + 0.5))
    return lang.tr("{0}% against the {1} days before", ("+" if change > 0 else "") + str(change), str(half))


def _counts(page, title, rows, icon):
    if len(rows) == 0:
        return
    ui.section(page, title)
    lst = Container(BoxLayout.y())
    most = 1
    for r in rows:
        most = max(most, r.count())
    for r in rows:
        lst.add(ui.row(icon, r.name(), "", ui.label(str(r.count()), "SvValue")))
        lst.add(Chart.Meter("Sv", r.count() / float(most)))
    page.add(lst)


class OwnerForm(livechannel.Adapter):
    def __init__(self):
        super().__init__()
        self._form = ui.home("Owner")
        self.menu = Menu(self._form, nav.OWNER)
        self.page = ui.page()

    def form(self):
        return self._form

    def start(self):
        from slate.owner import boardform, catalogform, policyform, staffingform
        from slate.ui import settingsform
        f = self._form
        self.menu.item(FontImage.MATERIAL_DASHBOARD, "Dashboard", "dashboard", lambda: f.showBack())
        self.menu.item(FontImage.MATERIAL_VIEW_WEEK, "Day board", "board", lambda: boardform.show(f))
        self.menu.item(FontImage.MATERIAL_VIEW_TIMELINE, "Staffing", "staffing", lambda: staffingform.show(f))
        self.menu.item(FontImage.MATERIAL_SPA, "Services", "services",
                       lambda: catalogform.show(f, catalogform.SERVICES))
        self.menu.item(FontImage.MATERIAL_PEOPLE, "Providers", "providers",
                       lambda: catalogform.show(f, catalogform.PROVIDERS))
        self.menu.item(FontImage.MATERIAL_PLACE, "Locations", "locations",
                       lambda: catalogform.show(f, catalogform.LOCATIONS))
        self.menu.item(FontImage.MATERIAL_CHAIR, "Rooms and equipment", "resources",
                       lambda: catalogform.show(f, catalogform.RESOURCES))
        self.menu.item(FontImage.MATERIAL_RULE, "Booking rules", "policy", lambda: policyform.show(f))
        bar = Container(BorderLayout())
        bar.setUIID("SvHomeBar")
        bar.add(BorderLayout.WEST, self.menu.flatButton())
        bar.add(BorderLayout.CENTER, ui.label("Dashboard", "SvTitle"))
        bar.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_SETTINGS, "Settings", "home-settings",
                                           lambda e: settingsform.show(f)))
        self.page.setName("dashboard")
        ui.pull(self.page, self._load)
        shell = Container(BorderLayout())
        shell.add(BorderLayout.NORTH, bar)
        shell.add(BorderLayout.CENTER, self.page)
        f.add(shell)
        self.menu.install()

        def shown(e):
            livechannel.listen(self)
            self._load()

        f.addShowListener(shown)

    def appointmentChanged(self, id, state):
        self._load()

    def _load(self):
        api.owner().dashboard(Net.to(self._show, ui.fail))

    def _show(self, d):
        from slate.owner import boardform, staffingform
        f = self._form
        if not nav.isHome(f):
            return
        page = self.page
        page.removeAll()
        top = ui.stats(3)
        top.stat(str(d.booked()), "Booked", "stat-booked")
        top.stat(str(d.completed()), "Done", "stat-completed")
        top.stat(ui.moneyShort(d.revenueCents(), d.currency()), "Taken", "stat-revenue")
        page.add(top)
        second = ui.stats(3)
        second.stat(str(d.utilisation()) + "%", "Hours filled", "stat-utilisation")
        shown = d.completed() + d.noShows()
        second.stat("0%" if shown == 0 else str(d.noShows() * 100 // shown) + "%", "No-show rate",
                    "stat-no-shows")
        second.stat(str(d.cancelled()), "Cancelled", "stat-cancelled")
        page.add(second)
        ui.section(page, "Bookings a day")
        days = [float(v.intValue()) for v in d.bookedByDay()]
        page.add(Chart.of("Sv", "chart-booked", days, lang.tr("{0} days ago", str(len(days) - 1)),
                          lang.tr("Today")))
        t = trend(days)
        if t is not None:
            change = ui.label(t, "SvCaption")
            change.setName("booked-trend")
            page.add(change)
        _counts(page, "Most booked", d.topServices(), FontImage.MATERIAL_SPA)
        _counts(page, "Busiest providers", d.providerLoad(), FontImage.MATERIAL_PERSON)
        page.add(ui.primary("Open the day board", "open-board", lambda e: boardform.show(f)))
        page.add(ui.secondary("Plan the week", "open-staffing", lambda e: staffingform.show(f)))
        layouts.broaden(page)
        ui.relayout(page)
