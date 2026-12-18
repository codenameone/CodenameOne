"""The menu of a home screen: who is signed in, which of the app's modes this
is, the places that mode has, and the way to another mode.

Each mode fills in its own places with item(); nothing here knows what a
technician's or a dispatcher's are. What is the same for all of them is the
top -- the person and the mode -- and the bottom: the other modes the
account's roles open, Settings, and signing out. An account with one role is
offered no other mode, because it has none.

It slides in over the screen as a layer of the screen's own, not as the title
bar's side menu: the home screens have no title bar, and on a desktop the
title bar's menu is handed to the window's.
"""
from java.com.codename1.ui import Button, CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from fieldline.net import session
from fieldline.ui import ui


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
        """``mode`` is the mode ``form`` is the home of: nav.FIELD or
        nav.DISPATCH."""
        self._form = form
        self._mode = mode
        self._layer = Container(BorderLayout())
        self._places = Container(BoxLayout.y())
        self._panel = _Panel()
        self._panel.setUIID("WlMenu")
        self._panel.setSafeArea(True)
        self._panel.setGrabsPointerEvents(True)
        self._panel.setName("menu")
        self._build()
        # What is left of the screen beside the menu: dimmed, and a tap on it
        # puts the menu away.
        dim = Button("", "WlScrim")
        dim.setName("menu-dim")
        dim.addActionListener(lambda e: self.close())
        self._layer.add(BorderLayout.WEST, self._panel)
        self._layer.add(BorderLayout.CENTER, dim)
        self._layer.setHidden(True)
        self._layer.setVisible(False)

    def install(self):
        """Adds the menu to the screen, closed, as its top layer. Call it
        after the screen's own content has been added."""
        self._form.add(self._layer)

    def button(self):
        """The round button that opens the menu, for the screen to place."""
        return ui.round(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())

    def flatButton(self):
        """The button that opens the menu, for a screen with a bar and no
        map."""
        return ui.flat(FontImage.MATERIAL_MENU, "menu-open", lambda e: self.open())

    def item(self, glyph, words, name, go):
        """Adds one of the mode's own places; the button's name is ``menu-``
        and ``name``."""
        self._places.add(self._entry(glyph, words, "menu-" + name, go))
        return self

    def open(self):
        if not self._layer.isHidden():
            return
        self._layer.setHidden(False)
        self._layer.setVisible(True)
        self._form.getContentPane().revalidate()
        # Laid out where it belongs; started from off the edge it comes from,
        # which is the right-hand one in a right-to-left language.
        self._panel.setX(self._layer.getWidth() if self._panel.isRTL() else -self._panel.getWidth())
        self._layer.animateLayout(200)

    def close(self):
        if self._layer.isHidden():
            return
        self._layer.setHidden(True)
        self._layer.setVisible(False)
        self._form.getContentPane().revalidate()

    def _build(self):
        from fieldline.ui import nav, settingsform
        user = session.user()
        top = Container(BoxLayout.y())
        top.setUIID("WlMenuTop")
        who = Container(BorderLayout())
        names = Container(BoxLayout.y())
        names.add(ui.label(user.displayName(), "WlMenuName"))
        names.add(ui.label(user.username(), "WlMenuDetail"))
        who.add(BorderLayout.WEST, ui.avatar(user.displayName()))
        who.add(BorderLayout.CENTER, names)
        top.add(who)
        # Which of the apps this is, said in words at the top of each.
        top.add(FlowLayout.encloseIn(ui.badge("Dispatch" if self._mode == nav.DISPATCH else "In the field",
                                              "WlModeBadge")))

        lst = Container(BoxLayout.y())
        lst.setScrollableY(True)
        lst.setScrollVisible(False)
        lst.add(self._places)
        # The other mode, for an account whose roles open both.
        desk = user.dispatcher() or user.admin()
        if desk and user.technician():
            lst.add(ui.label("Switch to", "WlMenuLabel"))
            if self._mode == nav.FIELD:
                lst.add(self._other(FontImage.MATERIAL_VIEW_TIMELINE, "Dispatch board", nav.DISPATCH))
            else:
                lst.add(self._other(FontImage.MATERIAL_HANDYMAN, "My day", nav.FIELD))

        bottom = Container(BoxLayout.y())
        bottom.setUIID("WlMenuBottom")
        bottom.add(self._entry(FontImage.MATERIAL_SETTINGS, "Settings", "menu-settings",
                               lambda: settingsform.show(self._form)))
        bottom.add(self._entry(FontImage.MATERIAL_LOGOUT, "Sign out", "menu-signOut", nav.signOut))

        self._panel.add(BorderLayout.NORTH, top)
        self._panel.add(BorderLayout.CENTER, lst)
        self._panel.add(BorderLayout.SOUTH, bottom)

    def _other(self, glyph, words, to):
        from fieldline.ui import nav
        return self._entry(glyph, words, "switch-" + to, lambda: nav.switchTo(to))

    def _entry(self, glyph, words, name, go):
        entry = Button(words, "WlMenuItem")
        entry.setName(name)
        ui.icon(entry, glyph, 3.8)

        def clicked(e):
            self.close()
            go()

        entry.addActionListener(clicked)
        return entry
