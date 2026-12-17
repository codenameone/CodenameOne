"""The first screen: a run the bot plays on the page behind the menu, the
name, the three ways to play, and -- for a player who signed in -- their
bests, their ink and the way to everything else."""
from java.com.codename1.ui import Button, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.java.lang import System

from papercut.engage import ads
from papercut.net import session
from papercut.play import arena as ar
from papercut.play import hud
from papercut.play.arena import Arena
from papercut.play.arenaview import ArenaView, Host
from papercut.play.bot import Bot
from papercut.ui import ui


def dailySeed():
    """The day's seed for a guest, the same for everyone on the same UTC day.
    A signed-in player gets the server's, which an admin can override."""
    return System.currentTimeMillis() // 86400000 * 2654435761 + 17


class _Attract(Host):
    def __init__(self, view):
        self._view = view

    def runOver(self, arena):
        self._view.setArena(Arena(ar.CLASSIC, System.currentTimeMillis()))

    def hudChanged(self):
        # The menu shows no score.
        pass


class HomeForm(Form):
    def __init__(self):
        from papercut.ui import (achievementsform, friendsform, leaderboardform, nav, settingsform, shopform,
                                 signinform)
        super().__init__(BorderLayout())
        self.setName("home")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        attract = ArenaView(Arena(ar.CLASSIC, System.currentTimeMillis()))
        self._attract = attract
        attract.setAutopilot(Bot(0.8))
        attract.setHost(_Attract(attract))

        me = session.user()
        menu = Container(BoxLayout.y(), "Card")
        menu.setName("menu")
        menu.add(Label("Papercut", "CardTitle"))
        menu.add(Label("Cut, fold, survive." if me is None else "Hello, " + me.displayName(), "CardText"))
        menu.add(self._play("Classic", ar.CLASSIC, "Button", "playClassic"))
        menu.add(self._play("Today's sheet", ar.DAILY, "Secondary", "playDaily"))
        menu.add(self._play("Fold", ar.FOLD, "Secondary", "playFold"))
        if me is not None:
            menu.add(Label("Best " + hud.format(me.bestClassic()) + "   ink " + str(me.inkCoins()), "Muted"))

        tools = Container(GridLayout(1, 5), "Container")
        tools.add(self._tool(FontImage.MATERIAL_LEADERBOARD, "boards", leaderboardform.show))
        tools.add(self._tool(FontImage.MATERIAL_STOREFRONT, "shop", shopform.show))
        tools.add(self._tool(FontImage.MATERIAL_EMOJI_EVENTS, "achievements", achievementsform.show))
        tools.add(self._tool(FontImage.MATERIAL_GROUP, "friends", friendsform.show))
        tools.add(self._tool(FontImage.MATERIAL_SETTINGS, "settings", settingsform.show))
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
        layers = Container(LayeredLayout())
        layers.add(attract).add(front)
        self.add(BorderLayout.CENTER, layers)
        self.addShowListener(lambda e: attract.start())

    def _play(self, name, mode, uiid, id):
        from papercut.ui import runs
        b = Button(name, uiid)
        b.setName(id)

        def go(e):
            self._attract.stop()
            runs.play(mode)

        b.addActionListener(go)
        return b

    def _tool(self, icon, name, show):
        from papercut.ui import signinform
        b = Button("", "HudButton")
        b.setName(name)
        FontImage.setMaterialIcon(b, icon, 4.5)

        def go(e):
            self._attract.stop()
            if session.user() is None and name != "settings":
                signinform.show()
            else:
                show()

        b.addActionListener(go)
        return b
