"""The menu of a home screen: who is signed in, which of the app's modes this
is, the places that mode has, and the way to another mode.

Each mode fills in its own places with ``item``; nothing here knows what a
client's or the owner's are. What is the same for all of them is the top --
the person and the mode -- and the bottom: the other modes the account's roles
open, Settings, and signing out.

It slides in over the screen as a layer of the screen's own. On a wide window
there is room to keep it in view, so it is docked down the side of the home
screen and of every screen opened from it, with the place that is open
marked, and the button that opens it is not shown."""
from java.com.codename1.ui import Button, CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout

from slate.net import session
from slate.ui import layouts, lang, ui

# The menu of the home screen showing on a wide window, which every screen
# opened from it docks beside its own content; None on a phone and while
# nobody is signed in.
_docked = None
# The width of the docked menu, in millimetres.
_SIDE_MM = 58.0
# The name of the place last opened from the docked menu.
_picked = None
# The client property that marks a screen whose menu is docked.
_DOCKED = "slate.docked"


class _Panel(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        # Most of a phone's width, and no wider than a menu wants to be on a
        # tablet or a desktop.
        size = super().calcPreferredSize()
        size.setWidth(min(CN.getDisplayWidth() * 5 // 6, CN.convertToPixels(78.0)))
        return size


class _Dock(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        # As wide on every screen, whatever its longest entry.
        size = super().calcPreferredSize()
        size.setWidth(CN.convertToPixels(_SIDE_MM))
        return size


class Menu:
    def __init__(self, form, mode):
        self.form = form
        self.mode = mode
        # The mode's places as they were added: icon, words, name, what each does.
        self.items = []
        self.layer = Container(BorderLayout())
        self.places = Container(BoxLayout.y())
        self.panel = _Panel()
        self.panel.setUIID("SvMenu")
        self.panel.setSafeArea(True)
        self.panel.setGrabsPointerEvents(True)
        self.panel.setName("menu")
        self._build(self.panel, self.places)
        # What is left of the screen beside the menu: dimmed, and a tap on it
        # puts the menu away.
        dim = Button("", "SvScrim")
        dim.setName("menu-dim")
        dim.addActionListener(lambda e: self.close())
        self.layer.add(BorderLayout.WEST, self.panel)
        self.layer.add(BorderLayout.CENTER, dim)
        self.layer.setHidden(True)
        self.layer.setVisible(False)

    def install(self):
        """Adds the menu to the screen, closed, as its top layer. Call it after
        the screen's own content has been added."""
        global _docked, _picked
        if layouts.wide():
            _docked = self
            _picked = None if not self.items else self.items[0][2]
            dock(self.form)
            return
        self.form.add(self.layer)

    def _side(self):
        """A fresh copy of the menu for the side of a screen, with the place that
        is open marked."""
        d = _Dock()
        d.setUIID("SvMenuDock")
        d.setName("menu")
        docks = Container(BoxLayout.y())
        for icon, text, name, go in self.items:
            def chosen(name=name, go=go):
                # Marked before the place opens, so that its screen docks with
                # it marked.
                global _picked
                _picked = name
                go()

            e = self._entry(icon, text, "menu-" + name, chosen)
            if name == _picked:
                e.setUIID("SvMenuItemPicked")
            docks.add(e)
        self._build(d, docks)
        return d

    def button(self):
        """The round button that opens the menu, for the screen to place."""
        b = ui.roundButton(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())
        b.setAccessibilityText(lang.tr("Menu"))
        return b

    def flatButton(self):
        """The button that opens the menu, for a screen with a bar and no map."""
        b = ui.flat(FontImage.MATERIAL_MENU, "Menu", "menu-open", lambda e: self.open())
        # Docked, the menu is in view and there is nothing to open.
        b.setHidden(layouts.wide())
        return b

    def item(self, icon, text, name, go):
        """Adds one of the mode's own places; the button's name is ``menu-``
        and ``name``."""
        self.places.add(self._entry(icon, text, "menu-" + name, go))
        self.items.append((icon, text, name, go))
        return self

    def open(self):
        if not self.layer.isHidden():
            return
        self.layer.setHidden(False)
        self.layer.setVisible(True)
        self.form.getContentPane().revalidate()
        # Laid out where it belongs; started from off the edge it comes from,
        # which is the right-hand one in a right-to-left language.
        self.panel.setX(self.layer.getWidth() if self.panel.isRTL() else -self.panel.getWidth())
        self.layer.animateLayout(200)

    def close(self):
        if self.layer.isHidden():
            return
        self.layer.setHidden(True)
        self.layer.setVisible(False)
        self.form.getContentPane().revalidate()

    def _build(self, panel, places):
        from slate.ui import nav, settingsform
        user = session.user()
        top = Container(BoxLayout.y())
        top.setUIID("SvMenuTop")
        who = Container(BorderLayout())
        names = Container(BoxLayout.y())
        names.add(ui.label(user.displayName(), "SvMenuName"))
        names.add(ui.label(user.username(), "SvMenuDetail"))
        who.add(BorderLayout.WEST, ui.avatar(user.displayName()))
        who.add(BorderLayout.CENTER, names)
        top.add(who)
        # Which of the apps this is, said in words at the top of each.
        words = "Owner" if self.mode == nav.OWNER else "My diary" if self.mode == nav.PROVIDER else "Booking"
        top.add(FlowLayout.encloseIn(ui.badge(words, "SvModeBadge")))
        lst = Container(BoxLayout.y())
        lst.setScrollableY(True)
        lst.setScrollVisible(False)
        lst.add(places)
        # The other modes, for an account whose roles open more than one. Every
        # account can book; a diary and the business are granted.
        if user.provider() or user.owner() or self.mode != nav.CLIENT:
            lst.add(ui.label("Switch to", "SvMenuLabel"))
            if self.mode != nav.CLIENT:
                lst.add(self._other(FontImage.MATERIAL_EVENT_AVAILABLE, "Book", nav.CLIENT))
            if user.provider() and self.mode != nav.PROVIDER:
                lst.add(self._other(FontImage.MATERIAL_CALENDAR_MONTH, "My diary", nav.PROVIDER))
            if user.owner() and self.mode != nav.OWNER:
                lst.add(self._other(FontImage.MATERIAL_STOREFRONT, "Run the business", nav.OWNER))
        bottom = Container(BoxLayout.y())
        bottom.setUIID("SvMenuBottom")
        bottom.add(self._entry(FontImage.MATERIAL_SETTINGS, "Settings", "menu-settings",
                               lambda: settingsform.show(self.form)))
        bottom.add(self._entry(FontImage.MATERIAL_LOGOUT, "Sign out", "menu-signOut", nav.signOut))
        panel.add(BorderLayout.NORTH, top)
        panel.add(BorderLayout.CENTER, lst)
        panel.add(BorderLayout.SOUTH, bottom)

    def _other(self, icon, text, to):
        from slate.ui import nav
        return self._entry(icon, text, "switch-" + to, lambda: nav.switchTo(to))

    def _entry(self, icon, text, name, go):
        e = Button(text, "SvMenuItem")
        e.setName(name)
        ui.icon(e, icon, 3.8)

        def clicked(ev):
            self.close()
            go()

        e.addActionListener(clicked)
        return e


def dock(screen):
    """Docks the menu of the home screen down the side of ``screen``, on a wide
    window while someone is signed in; does nothing anywhere else."""
    global _picked
    if _docked is None or not layouts.wide() or screen.getClientProperty(_DOCKED) is True:
        return
    screen.putClientProperty(_DOCKED, True)
    # A screen that is one of the places marks it; one opened from a place --
    # a member, an account -- keeps the place it came from.
    for item in _docked.items:
        if lang.tr(item[1]) == screen.getTitle():
            _picked = item[2]
    side = _docked._side()
    from slate.ui.screen import Screen
    if isinstance(screen, Screen):
        screen.dockBeside(side)
        return
    # A home screen: its content is layered, and built once.
    content = screen.getContentPane()
    rest = Container(LayeredLayout())
    while content.getComponentCount() > 0:
        child = content.getComponentAt(0)
        content.removeComponent(child)
        rest.add(child)
    both = Container(BorderLayout())
    both.add(BorderLayout.WEST, side)
    both.add(BorderLayout.CENTER, rest)
    content.add(both)


def undock():
    """Forgets the docked menu: nobody is signed in any more."""
    global _docked, _picked
    _docked = None
    _picked = None
