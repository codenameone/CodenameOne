"""The first screen: a shipped level playing itself behind the menu (the
solver's own run, replayed), the name, the way into the map and today's
challenge, and the way to everything else."""
from java.com.codename1.ui import Button, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codenameone.examples.ledge.levels import LevelPack
from java.java.lang import System

from ledge.engage import ads
from ledge.net import session
from ledge.play.ledgeview import Host, LedgeView
from ledge.ui import ui


class _AttractHost(Host):
    def __init__(self, home):
        super().__init__()
        self._home = home

    def hudChanged(self, view):
        # The menu shows no HUD.
        pass

    def finished(self, view):
        self._home._next()


class HomeForm(Form):
    def __init__(self):
        super().__init__(BorderLayout())
        from ledge.ui import (achievementsform, editorform, friendsform, leaderboardform, settingsform,
                              shopform, signinform, worldmapform)
        from ledge.ui import nav
        from ledge.ui import runs
        self.setName("home")
        self.setUIID("PlayForm")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        self._layers = Container(LayeredLayout())
        self._demo = int(System.currentTimeMillis() // 1000 % len(LevelPack.IDS))
        self._attract = self._makeAttract(self._demo)
        self._layers.add(self._attract)

        me = session.user()
        menu = Container(BoxLayout.y(), "Card")
        menu.setName("menu")
        title = Label("LEDGE", "Logo")
        menu.add(FlowLayout.encloseCenter(title))
        menu.add(FlowLayout.encloseCenter(Label("Run. Jump. Climb higher." if me is None
                                                else "Hello, " + me.displayName(), "CardText")))
        menu.add(self._go("Play", "Button", "play", lambda e: worldmapform.show()))
        menu.add(self._go("Daily challenge", "Secondary", "playDaily", lambda e: runs.play(runs.DAILY)))
        stars = Label(str(runs.totalStars()) + " / " + str(len(LevelPack.IDS) * 3), "Muted")
        stars.setName("totalStars")
        FontImage.setMaterialIcon(stars, FontImage.MATERIAL_STAR, ui.iconMm(3))
        coins = "" if me is None else "    " + str(me.coins()) + " coins"
        stars.setText(stars.getText() + coins)
        menu.add(FlowLayout.encloseCenter(stars))

        tools = Container(GridLayout(1, 6), "Container")
        tools.add(self._tool(FontImage.MATERIAL_LEADERBOARD, "boards", lambda e: leaderboardform.show()))
        tools.add(self._tool(FontImage.MATERIAL_STOREFRONT, "shop", lambda e: shopform.show()))
        tools.add(self._tool(FontImage.MATERIAL_EMOJI_EVENTS, "achievements", lambda e: achievementsform.show()))
        tools.add(self._tool(FontImage.MATERIAL_GROUP, "friends", lambda e: friendsform.show()))
        tools.add(self._tool(FontImage.MATERIAL_ARCHITECTURE, "editor", lambda e: editorform.open()))
        tools.add(self._tool(FontImage.MATERIAL_SETTINGS, "settings", lambda e: settingsform.show()))
        menu.add(tools)
        if me is None:
            menu.add(ui.button("Sign in for the boards", "Plain", "signIn", lambda e: signinform.show()))
        elif me.admin():
            menu.add(ui.button("Console", "Plain", "console", lambda e: nav.adminConsole()))

        front = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER))
        front.add(BorderLayout.CENTER, menu)
        banner = ads.banner(ui.adFree())
        if banner is not None:
            front.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(banner))
        self._layers.add(front)
        self.add(BorderLayout.CENTER, self._layers)
        self.addShowListener(lambda e: self._attract.start())

    def _makeAttract(self, index):
        """The level behind the menu. It replays the solver's log with the seed
        the log was recorded under, then moves on to the next level."""
        v = LedgeView(index, 1)
        v.setName("attract")
        v.setFocusable(False)
        v.setAutopilot(LevelPack.demo(index))
        v.setHost(_AttractHost(self))
        return v

    def _next(self):
        if self.getComponentForm() is None or self._attract.getParent() is None:
            return
        self._attract.stop()
        self._demo = (self._demo + 1) % len(LevelPack.IDS)
        fresh = self._makeAttract(self._demo)
        self._layers.replace(self._attract, fresh, None)
        self._attract = fresh
        self._attract.start()

    def _go(self, text, uiid, name, action):
        b = Button(text, uiid)
        b.setName(name)

        def clicked(e):
            self._attract.stop()
            action(e)

        b.addActionListener(clicked)
        return b

    def _tool(self, icon, name, go):
        b = Button("", "HudButton")
        b.setName(name)
        FontImage.setMaterialIcon(b, icon, 4.5)

        def clicked(e):
            from ledge.ui import signinform
            self._attract.stop()
            if session.user() is None and name != "settings" and name != "editor":
                signinform.show()
            else:
                go(e)

        b.addActionListener(clicked)
        return b
