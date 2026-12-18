"""The lobby: a table of characters playing among themselves behind the
menu, the ways to play, and -- for a player who signed in -- their bests,
their coins and the way to everything else."""
from java.com.codename1.ui import Button, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codenameone.examples.tells.poker import Bot, Personality, SeededRandom
from java.java.lang import System

from tells.engage import ads
from tells.net import session
from tells.play import hud, venue
from tells.play import table as tb
from tells.play.localdriver import LocalDriver
from tells.play.tableview import TableView
from tells.ui import ui


def dailySeed():
    """The day's seed for a guest, the same for everyone on the same UTC day.
    A signed-in player gets the server's, which an admin can override."""
    return System.currentTimeMillis() // 86400000 * 2654435761 + 17


class _Endless:
    """The lobby table's screen: when somebody takes it all, deal again."""

    def __init__(self, view):
        self._view = view

    def yourTurn(self, hand):
        pass

    def handOver(self, hand):
        pass

    def sessionOver(self, table):
        self._view.post(lambda: _deal(self._view))


def _deal(v):
    t = tb.Table(tb.SOLO, System.currentTimeMillis())
    t.setAutopilot(Bot(Personality.SHARK, SeededRandom(t.seed ^ 77)))
    LocalDriver(t, v, _Endless(v))


def _attractTable():
    """The lobby's table: five characters and a bot in your chair, playing
    forever, dealt again whenever somebody takes it all."""
    v = TableView(venue.BACK_ROOM, None)
    _deal(v)
    return v


class HomeForm(Form):
    def __init__(self):
        from tells.ui import (achievementsform, friendsform, leaderboardform, nav, onlineform, settingsform,
                              shopform, signinform)
        super().__init__(BorderLayout())
        self.setName("home")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        attract = _attractTable()
        self._attract = attract

        me = session.user()
        menu = Container(BoxLayout.y(), "Card")
        menu.setName("menu")
        menu.add(Label("Tells", "CardTitle"))
        menu.add(Label("Keep a straight face." if me is None else "Evening, " + me.displayName(), "CardText"))
        menu.add(self._online("Battle royale", "Button", "playRoyale", onlineform.royale))
        menu.add(self._online("Table with friends", "Secondary", "playFriends", lambda: onlineform.friends(None)))
        menu.add(self._play("Cash game", tb.SOLO, "Secondary", "playSolo"))
        menu.add(self._play("Poker face trainer", tb.TRAINER, "Secondary", "playTrainer"))
        menu.add(self._play("Daily table", tb.DAILY, "Secondary", "playDaily"))
        if me is not None:
            menu.add(Label("Best " + hud.format(me.bestSolo()) + " chips   " + str(me.coins()) + " coins", "Muted"))

        tools = Container(GridLayout(1, 5), "Container")
        tools.add(self._tool(FontImage.MATERIAL_LEADERBOARD, "boards", leaderboardform.show))
        tools.add(self._tool(FontImage.MATERIAL_STOREFRONT, "shop", shopform.show))
        tools.add(self._tool(FontImage.MATERIAL_EMOJI_EVENTS, "achievements", achievementsform.show))
        tools.add(self._tool(FontImage.MATERIAL_GROUP, "friends", friendsform.show))
        tools.add(self._tool(FontImage.MATERIAL_SETTINGS, "settings", settingsform.show))
        menu.add(tools)
        if me is None:
            menu.add(ui.button("Sign in to play online", "Plain", "signIn", lambda e: signinform.show()))
        elif me.admin():
            menu.add(ui.button("Console", "Plain", "console", lambda e: nav.adminConsole()))

        # The menu sits low, where a thumb reaches it, and leaves the top of
        # the screen to the table playing behind it.
        front = Container(BorderLayout())
        front.add(BorderLayout.SOUTH, ui.capped(menu, 110))
        banner = ads.banner(ui.adFree())
        if banner is not None:
            front.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(banner))
        layers = Container(LayeredLayout())
        layers.add(attract).add(front)
        self.add(BorderLayout.CENTER, layers)
        self.addShowListener(lambda e: attract.start())

    def deinitialize(self):
        """However the lobby is left -- a menu button, a sign-out, an
        invitation link -- its table stops; showing it again starts it."""
        self._attract.stop()
        super().deinitialize()

    def _online(self, name, uiid, id, go):
        """Online play needs an account: a guest is sent to sign in."""
        from tells.ui import signinform
        b = Button(name, uiid)
        b.setName(id)

        def click(e):
            self._attract.stop()
            if session.user() is None:
                signinform.show()
            else:
                go()

        b.addActionListener(click)
        return b

    def _play(self, name, mode, uiid, id):
        from tells.ui import runs
        b = Button(name, uiid)
        b.setName(id)

        def go(e):
            self._attract.stop()
            runs.play(mode)

        b.addActionListener(go)
        return b

    def _tool(self, icon, name, show):
        from tells.ui import signinform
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
