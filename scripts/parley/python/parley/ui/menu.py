"""The side menu of a home screen: who is signed in, the places to go, the mode
switch for an admin, settings and sign out."""
from java.com.codename1.ui import Button, CN, Container, FontImage
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from parley.net import session
from parley.ui import nav, ui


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
        self.form = form
        self.mode = mode
        self.layer = Container(BorderLayout())
        self.places = Container(BoxLayout.y())
        self.panel = _Panel()
        self.panel.setUIID("PlMenu")
        self.panel.setSafeArea(True)
        self.panel.setGrabsPointerEvents(True)
        self.panel.setName("menu")
        self._build()
        # What is left of the screen beside the menu: dimmed, and a tap on it
        # puts the menu away.
        dim = Button("", "PlScrim")
        dim.setName("menu-dim")
        dim.addActionListener(lambda e: self.close())
        self.layer.add(BorderLayout.WEST, self.panel)
        self.layer.add(BorderLayout.CENTER, dim)
        self.layer.setHidden(True)
        self.layer.setVisible(False)

    def install(self):
        self.form.add(self.layer)

    def button(self):
        return ui.roundButton(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())

    def flatButton(self):
        return ui.flat(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())

    def item(self, glyph, text, name, go):
        self.places.add(self._entry(glyph, text, "menu-" + name, go))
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
        from parley.ui import settingsform
        user = session.user()
        top = Container(BoxLayout.y())
        top.setUIID("PlMenuTop")
        who = Container(BorderLayout())
        names = Container(BoxLayout.y())
        names.add(ui.label(user.displayName(), "PlMenuName"))
        names.add(ui.label(user.username(), "PlMenuDetail"))
        who.add(BorderLayout.WEST, ui.avatar(user.displayName()))
        who.add(BorderLayout.CENTER, names)
        top.add(who)
        # Which of the three apps this is, said in words at the top of each.
        if self.mode == nav.ADMIN:
            top.add(FlowLayout.encloseIn(ui.badge("Admin mode", "PlModeBadge")))
        items = Container(BoxLayout.y())
        items.setScrollableY(True)
        items.setScrollVisible(False)
        items.add(self.places)
        # An admin chats like everyone else, and switches to administering.
        if user.admin():
            items.add(ui.label("Switch to", "PlMenuLabel"))
            if self.mode == nav.ADMIN:
                items.add(self._other(FontImage.MATERIAL_CHAT, "Chats", nav.CHATS))
            else:
                items.add(self._other(FontImage.MATERIAL_INSIGHTS, "Administration", nav.ADMIN))
        bottom = Container(BoxLayout.y())
        bottom.setUIID("PlMenuBottom")
        bottom.add(self._entry(FontImage.MATERIAL_SETTINGS, "Settings", "menu-settings",
                               lambda: settingsform.show(self.form)))
        bottom.add(self._entry(FontImage.MATERIAL_LOGOUT, "Sign out", "menu-signOut", nav.signOut))
        self.panel.add(BorderLayout.NORTH, top)
        self.panel.add(BorderLayout.CENTER, items)
        self.panel.add(BorderLayout.SOUTH, bottom)

    def _other(self, glyph, text, to):
        return self._entry(glyph, text, "switch-" + to, lambda: nav.switchTo(to))

    def _entry(self, glyph, text, name, go):
        entry = Button(text, "PlMenuItem")
        entry.setName(name)
        ui.icon(entry, glyph, 3.8)

        def picked(e):
            self.close()
            go()

        entry.addActionListener(picked)
        return entry
