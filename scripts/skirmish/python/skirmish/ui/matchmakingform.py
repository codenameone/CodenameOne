"""Waiting for a battle: the ranked queue, a challenge link of one's own, a
challenge link someone sent, or -- for an administrator -- a match to watch.
All four open the same game socket and differ only in the first thing they
say on it."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import InfiniteProgress, ShareButton
from java.com.codename1.ui import Display
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.skirmish.api import GameProtocol

from skirmish.battle.driver import OnlineDriver
from skirmish.engage import telemetry
from skirmish.net import api, gamelink
from skirmish.ui import nav, ui


def _hello(kind, *pairs):
    s = '{"type":"' + kind + '"'
    for k, v in pairs:
        s += ',"' + k + '":"' + v + '"'
    return s + "}"


def queue():
    """The ranked queue, matched by trophies; a bot fills in after a
    while."""
    _Matchmaking(_hello(GameProtocol.QUEUE), False).open("Finding an opponent", None)


def host():
    """A challenge of one's own: a code and a link to send to a friend."""
    def got(c):
        ui.later(lambda: _Matchmaking(_challenge(c.code()), False).open("Waiting for your friend", c))
    api.game().challenge(Net.to(got, ui.failed))


def join(code):
    """Someone else's challenge, opened from its link."""
    _Matchmaking(_challenge(code), False).open("Joining the challenge", None)


def spectate(matchId):
    _Matchmaking(_hello(GameProtocol.SPECTATE, ("match", matchId)), True).open("Connecting", None)


def _challenge(code):
    return _hello(GameProtocol.CHALLENGE, ("code", code))


class _Matchmaking:
    def __init__(self, hello, spectator):
        self._hello = hello
        self._spectator = spectator
        self._link = None
        self._driver = None
        self._battle = None
        self._cancelled = False

    def open(self, title, challenge):
        f = ui.form(title, "matchmaking")
        ui.back(f, self._cancel)
        f.setLayout(BoxLayout.yCenter())
        f.add(ui.centered(InfiniteProgress()))
        if challenge is not None:
            f.add(ui.label("Challenge code", "SectionTitle"))
            f.add(ui.centered(ui.label(challenge.code(), "ChallengeCode")))
            f.add(ui.text(challenge.url(), "ChallengeUrl"))
            share = ShareButton()
            share.setText("Send the link")
            share.setUIID("WoodButton")
            share.setName("shareChallenge")
            share.setTextToShare("Battle me in Skirmish: " + challenge.url())
            share.addActionListener(lambda e: telemetry.challengeShared())
            f.add(share)

            def copy(e):
                Display.getInstance().copyToClipboard(challenge.url())
                ui.toast("Copied")

            f.add(ui.stone("Copy the link", "copyChallenge", copy))
        f.add(ui.stone("Cancel", "cancel", lambda e: self._cancel()))
        f.show()
        self._link = gamelink.open(self.message, self.closed)

    def _cancel(self):
        self._cancelled = True
        if self._link is not None:
            self._link.send(_hello(GameProtocol.CANCEL))
            self._link.close()
        nav.home()

    def message(self, m):
        from skirmish.ui import battleform
        if self._cancelled:
            return
        kind = gamelink.text(m, "type")
        if kind == GameProtocol.READY:
            self._link.send(self._hello)
        elif kind == GameProtocol.START and self._driver is None:
            self._driver = OnlineDriver(self._link, m, self._spectator)
            self._battle = battleform.online(self._driver, self._spectator)
        elif kind == GameProtocol.ERROR or kind == GameProtocol.KICKED:
            why = "You were removed from the game." if kind == GameProtocol.KICKED else gamelink.text(m, "message")
            self._link.close()
            if self._driver is not None:
                self._driver.dispose()
            ui.toast(why)
            nav.home()
        elif self._driver is not None:
            self._driver.message(m)

    def closed(self, code):
        if self._cancelled:
            return
        if self._battle is not None:
            self._battle.lost()
        else:
            ui.toast("Could not reach the game server.")
            nav.home()
