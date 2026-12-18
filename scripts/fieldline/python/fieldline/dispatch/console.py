"""The back office on a wide window: a side bar of places, and the place.
Lists show what was picked from them beside them; the board is the board."""
from java.com.codename1.ui import Button, CN, Command, Container, FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from fieldline.net import session
from fieldline.ui import lang, layouts, ui

BOARD = "board"
JOBS = "jobs"
CREW = "crew"
TIME_OFF = "timeoff"
INTAKE = "intake"
RUNS = "runs"
ASSISTANT = "assistant"
ACCOUNTS = "accounts"
REPORTS = "reports"
RULES = "rules"
RATES = "rates"
TIMESHEETS = "timesheets"
_SIDE_MM = 52.0
_MASTER_MM = 100.0
_ADMIN_ONLY = (ACCOUNTS, CREW, RULES, RATES, TIMESHEETS)


class _State:
    # The place open when the window stopped being wide, to reopen.
    resume = BOARD


_state = _State()


def fits():
    """Whether the back office should be the console: a window wide enough
    for the plan and an inspector beside it."""
    return layouts.wide()


class _SidePanel(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        size.setWidth(CN.convertToPixels(_SIDE_MM))
        return size


class _Master(Container):
    def __init__(self, body):
        super().__init__(BorderLayout())
        self._body = body

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        half = self._body.getWidth() // 2 if self._body.getWidth() > 0 else 2147483647
        size.setWidth(min(CN.convertToPixels(_MASTER_MM), half))
        return size


class _Wide:
    """A list on the left of the room, and what was picked from it beside
    it."""

    def __init__(self, console, place):
        self._console = console
        self._id = place
        self._detail = Container(BorderLayout())
        self._picked = None

    def fill(self):
        body = self._console._body
        master = _Master(body)
        master.setUIID("WlMaster")
        master.add(BorderLayout.CENTER, _content(self._id, self))
        body.removeAll()
        body.add(BorderLayout.WEST, master)
        body.add(BorderLayout.CENTER, self._detail)
        self._picked = None
        self._nothing()

    def _nothing(self):
        self._detail.removeAll()
        none = ui.empty(FontImage.MATERIAL_TOUCH_APP, "Nothing selected", "Pick a row from the list to see it here.")
        none.setName("nothing")
        self._detail.add(BorderLayout.CENTER, none)

    def detail(self, title, name, content):
        self._detail.removeAll()
        bar = Container(BorderLayout())
        bar.setUIID("WlPaneBar")
        bar.add(BorderLayout.CENTER, ui.label(title, "WlPaneTitle"))
        holder = Container(BorderLayout())
        holder.setName(name)
        holder.add(BorderLayout.CENTER, content)
        self._detail.add(BorderLayout.NORTH, bar)
        self._detail.add(BorderLayout.CENTER, holder)
        ui.viewed(name)
        layouts.dress(self._detail)
        self._console._form.revalidate()

    def picked(self, row):
        if self._picked is not None:
            self._picked.setUIID("WlDeskRow" if layouts.desktopLook() else "WlRow")
        self._picked = row
        row.setUIID("WlDeskRowPicked" if layouts.desktopLook() else "WlRowPicked")

    def reload(self):
        self.fill()
        layouts.dress(self._console._form)
        self._console._form.revalidate()

    def form(self):
        return self._console._form


def _content(place, host):
    from fieldline.dispatch import backoffice, labour
    if place == JOBS:
        return backoffice.jobs(host)
    if place == CREW:
        return backoffice.crew(host)
    if place == ACCOUNTS:
        return backoffice.accounts(host)
    if place == RATES:
        return labour.rates(host)
    if place == TIMESHEETS:
        return labour.timesheets(host)
    return backoffice.runs(host)


def _entry(glyph, words, name, go):
    entry = Button(words, "WlSideItem")
    entry.setName(name)
    ui.icon(entry, glyph, 3.4)
    entry.addActionListener(lambda e: go())
    return entry


class Console:
    def __init__(self):
        self._form = Form("", BorderLayout())
        self._body = Container(BorderLayout())
        self._ids = []
        self._items = []
        self._icons = []
        self._side = None
        self._board = None
        self._place = BOARD
        self._panes = None
        self._form.setUIID("WlForm")
        self._form.setName("Console")
        ui.watch(self._form)
        self._form.setScrollable(False)
        self._window = CN.isDesktop() and self._form.getToolbar().getParent() is None
        if not self._window:
            self._form.getToolbar().hideToolbar()
        user = session.user()
        self._admin = user is not None and user.admin()

    def form(self):
        return self._form

    def start(self):
        from fieldline.dispatch import boardform, newjobform
        self._board = boardform.BoardForm(self._form,
                                          lambda: newjobform.show(self._form, lambda: self._board.load()),
                                          lambda: self._go(TIME_OFF))
        self._board.start()
        self._side = self._makeSide()
        screen = Container(BorderLayout())
        screen.setSafeArea(True)
        screen.add(BorderLayout.WEST, self._side)
        screen.add(BorderLayout.CENTER, self._body)
        self._form.add(BorderLayout.CENTER, screen)
        if self._window:
            self._menus()

        def changed():
            from fieldline.ui import nav
            _state.resume = self._place
            nav.home()

        layouts.onChange(self._form, changed)
        to = _state.resume
        _state.resume = BOARD
        self._go(to)

    def _go(self, place):
        from fieldline.dispatch import backoffice, intakeboard, reports, timeoffqueueform
        from fieldline.field import assistantform
        if place in _ADMIN_ONLY and not self._admin:
            place = BOARD
        self._place = place
        self._mark()
        self._body.removeAll()
        self._panes = None
        if place == JOBS:
            self._list("Jobs", place)
        elif place == CREW:
            self._list("Crew", place)
        elif place == RUNS:
            self._list("Planner runs", place)
        elif place == ACCOUNTS:
            self._list("Accounts", place)
        elif place == RATES:
            self._list("Labour rates", place)
        elif place == TIMESHEETS:
            self._list("Timesheets", place)
        elif place == REPORTS:
            self._page("Staffing", reports.page())
        elif place == RULES:
            self._page("Company settings", backoffice.rules())
        elif place == INTAKE:
            self._page("Intake", intakeboard.content(self._form, lambda: self._go(BOARD)))
        elif place == TIME_OFF:
            self._page("Time-off requests", timeoffqueueform.content(self._form))
        elif place == ASSISTANT:
            self._page("Assistant", assistantform.pane(self._form, None))
        else:
            self._title("Board")
            self._body.add(BorderLayout.CENTER, self._board.page())
            self._board.load()
            ui.viewed("Board")
        layouts.dress(self._form)
        self._form.revalidate()

    def _page(self, title, content):
        # A place that is one page: a pane bar over it.
        self._title(title)
        bar = Container(BorderLayout())
        bar.setUIID("WlPaneBar")
        bar.add(BorderLayout.CENTER, ui.label(title, "WlPaneTitle"))
        self._body.add(BorderLayout.NORTH, bar)
        self._body.add(BorderLayout.CENTER, content)
        ui.viewed(title)

    def _list(self, title, place):
        self._title(title)
        self._panes = _Wide(self, place)
        self._panes.fill()
        ui.viewed(title)

    def _title(self, title):
        if self._window:
            self._form.setTitle(lang.tr(title))

    def _mark(self):
        for place, item in zip(self._ids, self._items):
            item.setUIID("WlSidePicked" if place == self._place else "WlSideItem")
        layouts.dress(self._side)
        for item, glyph in zip(self._items, self._icons):
            ui.icon(item, glyph, 3.4)

    def _makeSide(self):
        from fieldline.ui import nav, settingsform
        panel = _SidePanel()
        panel.setUIID("WlSide")
        panel.setName("side")
        user = session.user()
        who = Container(BoxLayout.y())
        who.add(ui.plain("Fieldline", "WlSideName"))
        who.add(ui.plain(user.displayName(), "WlSideDetail"))
        lst = Container(BoxLayout.y())
        lst.setScrollableY(True)
        lst.setScrollVisible(False)
        lst.add(ui.label("Dispatch", "WlSideLabel"))
        self._addPlace(lst, BOARD, FontImage.MATERIAL_VIEW_TIMELINE, "Board")
        self._addPlace(lst, JOBS, FontImage.MATERIAL_HANDYMAN, "Jobs")
        self._addPlace(lst, INTAKE, FontImage.MATERIAL_VIEW_KANBAN, "Intake")
        self._addPlace(lst, TIME_OFF, FontImage.MATERIAL_BEACH_ACCESS, "Time-off requests")
        self._addPlace(lst, RUNS, FontImage.MATERIAL_HISTORY, "Planner runs")
        self._addPlace(lst, REPORTS, FontImage.MATERIAL_INSERT_CHART, "Staffing")
        self._addPlace(lst, ASSISTANT, FontImage.MATERIAL_AUTO_AWESOME, "Assistant")
        if self._admin:
            lst.add(ui.label("Admin", "WlSideLabel"))
            self._addPlace(lst, CREW, FontImage.MATERIAL_ENGINEERING, "Crew")
            self._addPlace(lst, TIMESHEETS, FontImage.MATERIAL_PUNCH_CLOCK, "Timesheets")
            self._addPlace(lst, RATES, FontImage.MATERIAL_PAYMENTS, "Labour rates")
            self._addPlace(lst, RULES, FontImage.MATERIAL_TUNE, "Company settings")
            self._addPlace(lst, ACCOUNTS, FontImage.MATERIAL_MANAGE_ACCOUNTS, "Accounts")
        if user.technician():
            lst.add(ui.label("Switch to", "WlSideLabel"))
            lst.add(_entry(FontImage.MATERIAL_DIRECTIONS_CAR, "My day", "switch-" + nav.FIELD,
                           lambda: nav.switchTo(nav.FIELD)))
        bottom = Container(BoxLayout.y())
        bottom.add(_entry(FontImage.MATERIAL_SETTINGS, "Settings", "menu-settings",
                          lambda: settingsform.show(self._form)))
        bottom.add(_entry(FontImage.MATERIAL_LOGOUT, "Sign out", "menu-signOut", nav.signOut))
        panel.add(BorderLayout.NORTH, who)
        panel.add(BorderLayout.CENTER, lst)
        panel.add(BorderLayout.SOUTH, bottom)
        return panel

    def _addPlace(self, lst, place, glyph, words):
        entry = _entry(glyph, words, "nav-" + place, lambda: self._go(place))
        self._ids.append(place)
        self._items.append(entry)
        self._icons.append(glyph)
        lst.add(entry)

    def _menus(self):
        # The window's menu bar: the places under Go, each with a key.
        from fieldline.dispatch import newjobform
        from fieldline.ui import nav, settingsform
        bar = self._form.getToolbar()
        for i, place in enumerate(self._ids):
            go = Command.create(self._items[i].getText(), None, lambda e, place=place: self._go(place))
            go.setDesktopMenu(lang.tr("Go"))
            go.setDesktopShortcut(chr(ord("1") + i))
            bar.addCommandToSideMenu(go)
        add = Command.create(lang.tr("New job"), None,
                             lambda e: newjobform.show(self._form, lambda: self._board.load()))
        add.setDesktopMenu(Command.DESKTOP_MENU_FILE)
        add.setDesktopShortcut("n")
        bar.addCommandToSideMenu(add)
        settings = Command.create(lang.tr("Settings"), None, lambda e: settingsform.show(self._form))
        settings.setDesktopMenu(Command.DESKTOP_MENU_PREFERENCES)
        settings.setDesktopShortcut(",")
        bar.addCommandToSideMenu(settings)
        signOut = Command.create(lang.tr("Sign out"), None, lambda e: nav.signOut())
        signOut.setDesktopMenu(Command.DESKTOP_MENU_FILE)
        bar.addCommandToSideMenu(signOut)


class _PhoneHost:
    def __init__(self, previous, title, which, lst):
        self._previous = previous
        self._title = title
        self._which = which
        self._list = lst

    def detail(self, heading, name, content):
        screen = ui.form(heading, name)
        ui.back(screen, self._list)
        screen.add(BorderLayout.CENTER, content)
        screen.show()

    def picked(self, row):
        pass

    def reload(self):
        phone(self._previous, self._title, self._which)

    def form(self):
        return self._list


def phone(previous, title, which):
    """The same pages on a phone, a screen each: from the board's menu."""
    from fieldline.dispatch import backoffice, labour, reports
    lst = ui.form(title, title)
    ui.back(lst, previous)
    host = _PhoneHost(previous, title, which, lst)
    if which == REPORTS:
        content = reports.page()
    elif which == RULES:
        content = backoffice.rules()
    elif which == CREW:
        content = backoffice.crew(host)
    elif which == RATES:
        content = labour.rates(host)
    elif which == TIMESHEETS:
        content = labour.timesheets(host)
    elif which == ACCOUNTS:
        content = backoffice.accounts(host)
    elif which == JOBS:
        content = backoffice.jobs(host)
    else:
        content = backoffice.runs(host)
    lst.add(BorderLayout.CENTER, content)
    lst.show()
