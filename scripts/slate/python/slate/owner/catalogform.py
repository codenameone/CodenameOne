"""The owner's catalogues: services, providers, locations and rooms."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage, TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.slate.api import LocationDto, ProviderDto, ResourceDto, ServiceDto

from slate.client import times
from slate.net import api
from slate.ui import layouts, ui
from slate.ui.split import Split

SERVICES = "services"
PROVIDERS = "providers"
LOCATIONS = "locations"
RESOURCES = "resources"


def text(page, caption, name, value):
    field = ui.field(page, caption, name, "")
    field.setText("" if value is None else value)
    return field


def number(page, caption, name, value):
    field = ui.field(page, caption, name, "", TextArea.NUMERIC)
    field.setText(str(value))
    return field


def num(field):
    t = field.getText().strip()
    negative = t.startswith("-")
    out = 0
    for c in (t[1:] if negative else t):
        if c < "0" or c > "9" or out > 100000000:
            break
        out = out * 10 + (ord(c) - ord("0"))
    return -out if negative else out


def _title(row):
    if isinstance(row, ServiceDto):
        return row.name()
    if isinstance(row, ProviderDto):
        return row.displayName()
    if isinstance(row, (LocationDto, ResourceDto)):
        return row.name()
    return ""


def _detail(row):
    if isinstance(row, ServiceDto):
        return times.length(row.minutes()) + ui.DOT + ui.money(row.priceCents(), row.currency()) \
            + ("" if row.active() else ui.DOT + "off")
    if isinstance(row, ProviderDto):
        return ("" if row.title() is None else row.title()) + ("" if row.active() else ui.DOT + "off")
    if isinstance(row, LocationDto):
        return row.address() + ui.DOT + row.timeZone()
    if isinstance(row, ResourceDto):
        return row.kind()
    return ""


class CatalogForm:
    def __init__(self, previous, kind):
        self.kind = kind
        self.list = ui.itemList("catalog")
        names = {SERVICES: "Services", PROVIDERS: "Providers", LOCATIONS: "Locations"}
        self.form = ui.form(names.get(kind, "Rooms and equipment"), "Catalog")
        ui.back(self.form, previous)
        add = None if kind == PROVIDERS else ui.primary("Add", "add", lambda e: self._edit(None))
        if layouts.wide():
            # Under the list it belongs to, not across the editor beside it.
            from java.com.codename1.ui import Container
            master = Container(BorderLayout())
            master.add(BorderLayout.CENTER, self.list)
            if add is not None:
                master.add(BorderLayout.SOUTH, add)
            self.split = Split(self.form, None, master)
        else:
            self.split = None
            if add is not None:
                self.form.add(BorderLayout.SOUTH, add)
            self.form.add(BorderLayout.CENTER, self.list)
        self.form.addShowListener(lambda e: self.load())
        layouts.onChange(self.form, lambda: CatalogForm(previous, kind).form.show())

    def load(self):
        failed = ui.failed(self.list, self.load)
        done = Net.to(lambda rows: self._fill(list(rows)), failed)
        o = api.owner()
        if self.kind == SERVICES:
            o.services(done)
        elif self.kind == PROVIDERS:
            o.providers(done)
        elif self.kind == LOCATIONS:
            o.locations(done)
        else:
            o.resources(done)

    def _icon(self):
        return {SERVICES: FontImage.MATERIAL_SPA, PROVIDERS: FontImage.MATERIAL_PERSON,
                LOCATIONS: FontImage.MATERIAL_PLACE}.get(self.kind, FontImage.MATERIAL_CHAIR)

    def _fill(self, rows):
        self.list.removeAll()
        first = None
        for i, row in enumerate(rows):
            holder = []
            tapped = ui.tap(ui.row(self._icon(), _title(row), _detail(row), None), "row-" + str(i),
                            lambda e, row=row, holder=holder: self._edit(row, holder[0]))
            holder.append(tapped)
            self.list.add(tapped)
            if first is None:
                first = tapped
        if len(rows) == 0:
            self.list.add(ui.empty(self._icon(), "Nothing here yet", "Add the first one below."))
        ui.relayout(self.list)
        if self.split is not None:
            self.split.clear()
            if first is not None:
                self._edit(rows[0], first)
            else:
                self._edit(None)

    def _edit(self, row, tapped=None):
        if self.split is not None:
            if tapped is not None:
                self.split.pick(tapped)
            detail = self.split.detail()
            detail.removeAll()
            detail.add(ui.label("Add", "SvHeading") if row is None else ui.plain(_title(row), "SvHeading"))
            self._fields(detail, row)
            layouts.dress(detail)
            ui.relayout(detail)
            return
        edit = ui.form("Add" if row is None else _title(row), "CatalogEdit")
        ui.back(edit, self.form)
        page = ui.page()
        self._fields(page, row)
        layouts.broaden(page)
        edit.add(BorderLayout.CENTER, page)
        edit.show()

    def _fields(self, page, row):
        if self.kind == SERVICES:
            self._service(page, row)
        elif self.kind == PROVIDERS:
            self._provider(page, row)
        elif self.kind == LOCATIONS:
            self._location(page, row)
        else:
            self._resource(page, row)

    def _saved(self):
        def done(x):
            ui.say("Saved")
            if self.split is not None:
                self.load()
            else:
                self.form.showBack()

        return Net.to(done, ui.fail)

    def _service(self, page, s):
        name = text(page, "Name", "name", "" if s is None else s.name())
        minutes = number(page, "Minutes", "minutes", 60 if s is None else s.minutes())
        price = number(page, "Price, in cents", "price", 5000 if s is None else int(s.priceCents()))
        before = number(page, "Buffer before, minutes", "buffer-before", 0 if s is None else s.bufferBefore())
        after = number(page, "Buffer after, minutes", "buffer-after", 10 if s is None else s.bufferAfter())
        capacity = number(page, "Clients at once", "capacity", 1 if s is None else s.capacity())
        deposit = number(page, "Deposit, percent (-1 uses the policy)", "deposit",
                         -1 if s is None else s.depositPercent())
        active = ui.toggle("active", s is None or s.active(), lambda on: None)
        page.add(ui.row(None, "Bookable", "", active))

        def save(e):
            dto = ServiceDto(None if s is None else s.id(), name.getText(), "" if s is None else s.description(),
                             "" if s is None else s.category(), num(minutes), num(price),
                             None if s is None else s.currency(), num(before), num(after), num(capacity),
                             1 if s is None else s.providersNeeded(), None if s is None else s.resourceKind(),
                             s is not None and s.online(), -1 if s is None else s.minNoticeMinutes(), num(deposit),
                             None if s is None else s.color(), "" if s is None else s.intakePrompt(), active.isOn(),
                             [] if s is None else s.providers())
            api.owner().saveService(dto, self._saved())

        page.add(ui.primary("Save", "save", save))

    def _provider(self, page, p):
        name = text(page, "Name", "name", p.displayName())
        title = text(page, "Title", "title", p.title())
        perDay = number(page, "Most appointments a day (0 for no limit)", "max-per-day", p.maxPerDay())
        continuous = number(page, "Longest stretch without a break, minutes", "max-continuous",
                            p.maxContinuousMinutes())
        rest = number(page, "Break after it, minutes", "break", p.breakMinutes())
        active = ui.toggle("active", p.active(), lambda on: None)
        page.add(ui.row(None, "Takes bookings", "", active))

        def save(e):
            dto = ProviderDto(p.username(), name.getText(), title.getText(), p.bio(), p.color(),
                              p.defaultLocation(), num(perDay), num(continuous), num(rest), active.isOn(),
                              p.services())
            api.owner().saveProvider(dto, self._saved())

        page.add(ui.primary("Save", "save", save))

    def _location(self, page, l):
        name = text(page, "Name", "name", "" if l is None else l.name())
        address = text(page, "Address", "address", "" if l is None else l.address())
        zone = text(page, "Time zone", "zone", "UTC" if l is None else l.timeZone())
        active = ui.toggle("active", l is None or l.active(), lambda on: None)
        page.add(ui.row(None, "Open", "", active))

        def save(e):
            dto = LocationDto(None if l is None else l.id(), name.getText(), address.getText(), zone.getText(),
                              active.isOn())
            api.owner().saveLocation(dto, self._saved())

        page.add(ui.primary("Save", "save", save))

    def _resource(self, page, r):
        name = text(page, "Name", "name", "" if r is None else r.name())
        what = text(page, "Kind (services ask for a kind)", "kind", "" if r is None else r.kind())
        where = text(page, "Location id", "location", "loc-main" if r is None else r.locationId())
        active = ui.toggle("active", r is None or r.active(), lambda on: None)
        page.add(ui.row(None, "In use", "", active))

        def save(e):
            dto = ResourceDto(None if r is None else r.id(), where.getText(), what.getText(), name.getText(),
                              active.isOn())
            api.owner().saveResource(dto, self._saved())

        page.add(ui.primary("Save", "save", save))


def show(previous, kind):
    CatalogForm(previous, kind).form.show()
