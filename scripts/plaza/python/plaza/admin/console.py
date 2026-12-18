"""The admin console on a wide window: a side bar of places, a list in the
middle and the thing picked from it beside the list."""
from java.com.codename1.ui import Button, CN, Command, Container, FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.util import UITimer

from plaza.admin import dashboard, networkform, panes as panesModule, reportsform, usersform
from plaza.net import session
from plaza.ui import lang, layouts, nav, settingsform, ui

_POLL_MILLIS = 5000
_HOME = "home"
_SIDE_MM = 56.0
_MASTER_MM = 100.0
_PLACES = ((_HOME, "Dashboard"), ("users", "People"), ("reports", "Reports"), ("network", "Network"))
_ICONS = (FontImage.MATERIAL_INSIGHTS, FontImage.MATERIAL_GROUP, FontImage.MATERIAL_FLAG,
          FontImage.MATERIAL_TUNE)

_resume = _HOME


def resumed():
    """The place to go back to after the window was narrowed and widened; None
    for the dashboard."""
    global _resume
    to = _resume
    _resume = _HOME
    return None if _HOME == to else to


class _Sized(Container):
    """A container whose preferred width is ``width()``."""

    def __init__(self, layout, width):
        super().__init__(layout)
        self._width = width

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        size.setWidth(self._width())
        return size


class _Places:
    def __init__(self, console):
        self._console = console

    def flagged(self):
        self._console.mark("users")
        usersform.showIn(self._console.panes, usersform.FLAGGED)

    def reports(self):
        self._console.go("reports")


class _Shown:
    def __init__(self, title, name, content):
        self.title = title
        self.name = name
        self.content = content


class _Wide(panesModule.Panes):
    def __init__(self, console):
        super().__init__()
        self._console = console
        self._open = []
        self._detail = Container(BorderLayout())
        self._shown = None
        self._picked = None

    def clear(self):
        del self._open[:]
        self._shown = None
        self._picked = None

    def list(self, title, name, content, shown):
        c = self._console
        self.clear()
        self._shown = shown
        master = _Sized(BorderLayout(), lambda: min(CN.convertToPixels(_MASTER_MM),
                                                    c.body.getWidth() // 2 if c.body.getWidth() > 0
                                                    else 2147483647))
        master.setUIID("PzMaster")
        master.setName(name)
        master.add(BorderLayout.CENTER, content)
        c.body.removeAll()
        c.body.add(BorderLayout.WEST, master)
        c.body.add(BorderLayout.CENTER, self._detail)
        c.title(title)
        ui.viewed(name)
        self._show()
        shown()

    def page(self, title, name, content):
        c = self._console
        self.clear()
        self._open.append(_Shown(title, name, content))
        c.body.removeAll()
        c.body.add(BorderLayout.CENTER, self._detail)
        c.title(title)
        self._show()

    def detail(self, title, name, content):
        del self._open[:]
        self.over(title, name, content)

    def over(self, title, name, content):
        self._open.append(_Shown(title, name, content))
        self._show()

    def back(self):
        if self._open:
            self._open.pop()
        self._show()

    def home(self):
        del self._open[:]
        self._picked = None
        self._show()
        if self._shown is not None:
            self._shown()

    def refresh(self):
        f = self._console.form()
        layouts.dress(f)
        ui.refresh(f)

    def form(self):
        return self._console.form()

    def picked(self, row):
        if self._picked is not None:
            self._picked.setUIID("PzRow")
        self._picked = row
        row.setUIID("PzRowPicked")

    def _show(self):
        d = self._detail
        d.removeAll()
        if not self._open:
            none = ui.empty(FontImage.MATERIAL_TOUCH_APP, "Nothing selected",
                            "Pick a row from the list to see it here.")
            none.setName("nothing")
            d.add(BorderLayout.CENTER, none)
        else:
            top = self._open[-1]
            ui.viewed(top.name)
            bar = Container(BorderLayout())
            bar.setUIID("PzPaneBar")
            if len(self._open) > 1:
                bar.add(BorderLayout.WEST, ui.flat(FontImage.MATERIAL_ARROW_BACK, "pane-back",
                                                   lambda e: self.back()))
            bar.add(BorderLayout.CENTER, ui.label(top.title, "PzPaneTitle"))
            holder = Container(BorderLayout())
            holder.setName(top.name)
            top.content.remove()
            holder.add(BorderLayout.CENTER, top.content)
            d.add(BorderLayout.NORTH, bar)
            d.add(BorderLayout.CENTER, holder)
        self.refresh()


class Console:
    def __init__(self):
        self._form = Form("", BorderLayout())
        f = self._form
        self.body = Container(BorderLayout())
        self._items = []
        self._place = _HOME
        self.panes = _Wide(self)
        f.setUIID("PzForm")
        f.setName("Admin")
        ui.watch(f)
        f.setScrollable(False)
        self._window = CN.isDesktop() and f.getToolbar().getParent() is None
        if not self._window:
            f.getToolbar().hideToolbar()
        self._dashboard = dashboard.Dashboard(True, _Places(self))
        self._side = self._sideBar()
        screen = Container(BorderLayout())
        screen.setSafeArea(True)
        screen.add(BorderLayout.WEST, self._side)
        screen.add(BorderLayout.CENTER, self.body)
        f.add(BorderLayout.CENTER, screen)
        if self._window:
            self._menus()

        def shown(e):
            if not layouts.wide():
                self._narrowed()
                return
            if _HOME == self._place:
                self._dashboard.shown()

        f.addShowListener(shown)
        f.addSizeChangedListener(lambda e: self._dashboard.fit())
        layouts.onChange(f, self._narrowed)

        def poll():
            if _HOME == self._place:
                self._dashboard.load()

        UITimer.timer(_POLL_MILLIS, True, f, poll)

    def form(self):
        return self._form

    def start(self):
        global _resume
        self._dashboard.start()
        to = _resume
        _resume = _HOME
        self.go(to)

    def _narrowed(self):
        global _resume
        _resume = self._place
        nav.home()

    def go(self, id):
        self.mark(id)
        if "users" == id:
            usersform.showIn(self.panes, "")
        elif "reports" == id:
            reportsform.showIn(self.panes)
        elif "network" == id:
            networkform.showIn(self.panes)
        else:
            self.panes.clear()
            self.body.removeAll()
            self.body.add(BorderLayout.CENTER, self._dashboard.page())
            self.title("Dashboard")
            ui.viewed("Admin")
            self.panes.refresh()
            if self._form.isVisible() and CN.getCurrentForm() is self._form:
                self._dashboard.shown()

    def mark(self, id):
        self._place = id
        for i in range(len(self._items)):
            self._items[i].setUIID("PzSidePicked" if _PLACES[i][0] == id else "PzSideItem")
        layouts.dress(self._side)
        for i in range(len(self._items)):
            ui.icon(self._items[i], _ICONS[i], 3.4)

    def title(self, title):
        if self._window:
            self._form.setTitle(lang.tr(title))

    def _sideBar(self):
        panel = _Sized(BorderLayout(), lambda: CN.convertToPixels(_SIDE_MM))
        panel.setUIID("PzSide")
        panel.setName("side")
        user = session.user()
        who = Container(BoxLayout.y())
        who.add(ui.plain(user.displayName(), "PzSideName"))
        who.add(ui.plain(user.username(), "PzSideDetail"))
        lst = Container(BoxLayout.y())
        lst.setScrollableY(True)
        lst.setScrollVisible(False)
        for i in range(len(_PLACES)):
            id = _PLACES[i][0]
            item = _entry(_ICONS[i], _PLACES[i][1], "nav-" + id, lambda id=id: self.go(id))
            self._items.append(item)
            lst.add(item)
        lst.add(ui.label("Switch to", "PzSideLabel"))
        lst.add(_entry(FontImage.MATERIAL_FORUM, "Feed", "switch-" + nav.FEED, lambda: nav.switchTo(nav.FEED)))
        bottom = Container(BoxLayout.y())
        bottom.add(_entry(FontImage.MATERIAL_SETTINGS, "Settings", "menu-settings",
                          lambda: settingsform.show(self._form)))
        bottom.add(_entry(FontImage.MATERIAL_LOGOUT, "Sign out", "menu-signOut", nav.signOut))
        panel.add(BorderLayout.NORTH, who)
        panel.add(BorderLayout.CENTER, lst)
        panel.add(BorderLayout.SOUTH, bottom)
        return panel

    def _menus(self):
        f = self._form
        for i in range(len(_PLACES)):
            id = _PLACES[i][0]
            go = Command.create(lang.tr(_PLACES[i][1]), None, lambda e, id=id: self.go(id))
            go.setDesktopMenu(lang.tr("Go"))
            go.setDesktopShortcut(chr(ord("1") + i))
            f.getToolbar().addCommandToSideMenu(go)
        settings = Command.create(lang.tr("Settings"), None, lambda e: settingsform.show(f))
        settings.setDesktopMenu(Command.DESKTOP_MENU_PREFERENCES)
        settings.setDesktopShortcut(",")
        f.getToolbar().addCommandToSideMenu(settings)
        signOut = Command.create(lang.tr("Sign out"), None, lambda e: nav.signOut())
        signOut.setDesktopMenu(Command.DESKTOP_MENU_FILE)
        f.getToolbar().addCommandToSideMenu(signOut)


def _entry(icon, text, name, go):
    b = Button(text, "PzSideItem")
    b.setName(name)
    ui.icon(b, icon, 3.4)
    b.addActionListener(lambda e: go())
    return b
