"""Playing a mission of a pack: its own cards' files fetched first, then a
battle with the mission's story told over it, scored on its replay."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Dialog
from java.com.codenameone.examples.skirmish.api import MissionResultDto
from java.com.codenameone.examples.skirmish.rules import Deck
from java.java.lang import System

from skirmish.battle import forgefiles
from skirmish.battle.driver import MissionDriver
from skirmish.net import api, session
from skirmish.ui import cardart, rewards, ui


def start(pack, missionId, test, back):
    files = []
    for c in pack.cards:
        if c.model() is not None and c.model().startswith("asset:"):
            files.append(c.model()[6:])
    forgefiles.fetch(files, lambda: ui.later(lambda: _battle(pack, missionId, test, back)), ui.failed)


class _End:
    def __init__(self, test, back):
        self._test = test
        self._back = back

    def finished(self, d):
        from skirmish.forge import packscreen
        cardart.use(None)
        stars = d.run().stars()
        if self._test:
            Dialog.show("Won" if stars > 0 else "Lost",
                        packscreen.starText(stars) + "  -- a test battle counts for nothing."
                        if stars > 0 else "The enemy won this one.", "OK", None)
            self._back()
            return

        def refused(status, message):
            ui.failed(status, message)
            self._back()

        api.forge().result(MissionResultDto(d.run().replay().encode()),
                           Net.to(lambda outcome: ui.later(lambda: rewards.show(outcome.reward(), self._back)),
                                  refused))

    def left(self, d):
        cardart.use(None)
        self._back()


def _battle(pack, missionId, test, back):
    from skirmish.ui import battleform
    m = pack.mission(missionId)
    cards = pack.cardSet()
    cardart.use(cards)
    driver = MissionDriver(pack, missionId, System.currentTimeMillis(),
                           _ownDeck(cards) if m.playerDeck is None else None)
    battleform.mission(driver, _End(test, back))


def _ownDeck(cards):
    """The player's saved deck when the pack's cards allow it, else the
    starter deck: a mission that leaves the deck to the player may still run
    on a pack that changed which cards there are."""
    user = session.user()
    if user is not None and user.deck() is not None:
        deck = list(user.deck())
        if cards.isValidDeck(deck):
            return deck
    return Deck.starter()
