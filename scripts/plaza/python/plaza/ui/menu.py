"""The menu of a home screen: who is signed in, which of the app's modes this
is, the places that mode has, and the way to another mode.

Each mode fills in its own places with ``item``; nothing here knows what a
member's or an admin's are. What is the same for all of them is the top --
the person and the mode -- and the bottom: the other modes the account's
roles open, Settings, and signing out. An account with one role is offered no
other mode, because it has none.

It slides in over the screen as a layer of the screen's own, not as the title
bar's side menu: the home screens have no title bar, and on a desktop the title
bar's menu is handed to the window's."""
from java.com.codename1.ui import Button, CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from plaza.net import session
from plaza.ui import ui


class _Panel(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        # Most of a phone's width, and no wider than a menu wants to be on a
        # tablet or a desktop.
        size = super().calcPreferredSize()
        size.setWidth(min(CN.getDisplayWidth() * 5 // 6, CN.convertToPixels(78.0)))
        return size


class Menu:
    def __init__(self, form, mode):
        """``mode`` is the mode ``form`` is the home of: ``nav.FEED`` or
        ``nav.ADMIN``."""
        self.form = form
        self.mode = mode
        self.layer = Container(BorderLayout())
        self.places = Container(BoxLayout.y())
        self.panel = _Panel()
        self.panel.setUIID("PzMenu")
        self.panel.setSafeArea(True)
        self.panel.setGrabsPointerEvents(True)
        self.panel.setName("menu")
        self._build()
        # What is left of the screen beside the menu: dimmed, and a tap on it
        # puts the menu away.
        dim = Button("", "PzScrim")
        dim.setName("menu-dim")
        dim.addActionListener(lambda e: self.close())
        self.layer.add(BorderLayout.WEST, self.panel)
        self.layer.add(BorderLayout.CENTER, dim)
        self.layer.setHidden(True)
        self.layer.setVisible(False)

    def install(self):
        """Adds the menu to the screen, closed, as its top layer. Call it after
        the screen's own content has been added."""
        self.form.add(self.layer)

    def button(self):
        """The round button that opens the menu, for the screen to place."""
        return ui.round(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())

    def flatButton(self):
        """The button that opens the menu, for a screen with a bar and no map."""
        return ui.flat(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())

    def item(self, icon, text, name, go):
        """Adds one of the mode's own places; the button's name is ``menu-``
        and ``name``."""
        self.places.add(self._entry(icon, text, "menu-" + name, go))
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

    def _build(self):
        from plaza.ui import nav, settingsform
        user = session.user()
        top = Container(BoxLayout.y())
        top.setUIID("PzMenuTop")
        who = Container(BorderLayout())
        names = Container(BoxLayout.y())
        names.add(ui.label(user.displayName(), "PzMenuName"))
        names.add(ui.label(user.username(), "PzMenuDetail"))
        who.add(BorderLayout.WEST, ui.avatar(user.displayName()))
        who.add(BorderLayout.CENTER, names)
        top.add(who)
        # Which of the two apps this is, said in words at the top of each.
        if self.mode == nav.ADMIN:
            words = "Admin mode"
        elif user.moderator():
            words = "Moderator"
        else:
            words = "Member"
        top.add(FlowLayout.encloseIn(ui.badge(words, "PzModeBadge")))
        lst = Container(BoxLayout.y())
        lst.setScrollableY(True)
        lst.setScrollVisible(False)
        lst.add(self.places)
        # The other modes, for an account whose roles open more than one.
        # Everyone is on the feed; administering is granted.
        if user.admin() or self.mode != nav.FEED:
            lst.add(ui.label("Switch to", "PzMenuLabel"))
            if self.mode != nav.FEED:
                lst.add(self._other(FontImage.MATERIAL_DYNAMIC_FEED, "Feed", nav.FEED))
            if user.admin() and self.mode != nav.ADMIN:
                lst.add(self._other(FontImage.MATERIAL_INSIGHTS, "Administration", nav.ADMIN))
        bottom = Container(BoxLayout.y())
        bottom.setUIID("PzMenuBottom")
        bottom.add(self._entry(FontImage.MATERIAL_SETTINGS, "Settings", "menu-settings",
                               lambda: settingsform.show(self.form)))
        bottom.add(self._entry(FontImage.MATERIAL_LOGOUT, "Sign out", "menu-signOut", nav.signOut))
        self.panel.add(BorderLayout.NORTH, top)
        self.panel.add(BorderLayout.CENTER, lst)
        self.panel.add(BorderLayout.SOUTH, bottom)

    def _other(self, icon, text, to):
        from plaza.ui import nav
        return self._entry(icon, text, "switch-" + to, lambda: nav.switchTo(to))

    def _entry(self, icon, text, name, go):
        e = Button(text, "PzMenuItem")
        e.setName(name)
        ui.icon(e, icon, 3.8)

        def clicked(ev):
            self.close()
            go()

        e.addActionListener(clicked)
        return e
