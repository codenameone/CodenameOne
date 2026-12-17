"""Building a deck: tap a card to put it in or take it out. The card list,
the costs and what makes a deck valid all come from the shared simulation
code, which the server checks the saved deck against with the same code."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, CN, Component, Container, Label
from java.com.codename1.ui.layouts import GridLayout
from java.com.codenameone.examples.skirmish.api import DeckDto
from java.com.codenameone.examples.skirmish.rules import Cards, Deck
from java.java.util import ArrayList

from skirmish.engage import telemetry
from skirmish.net import api, session
from skirmish.ui import cardart, nav, ui


def show():
    _DeckForm().build()


class _DeckForm:
    def __init__(self):
        self.deck = []
        self.summary = Label("", "DeckSummary")
        self.save = ui.wood("Save deck", "saveDeck", None)
        self.slots = []

    def build(self):
        if session.user().deck() is not None:
            self.deck.extend(session.user().deck())
        f = ui.form("Deck", "deck")
        ui.back(f, nav.home)
        f.add(self.summary)
        grid = Container(GridLayout(4))
        size = min(CN.convertToPixels(18),
                   (min(CN.convertToPixels(ui.MAX_COLUMN_MM), CN.getDisplayWidth()) - CN.convertToPixels(12)) // 4)
        for c in Cards.playable():
            b = Button("", cardart.card(c.id, size), "CardSlot")
            b.setName("deck-" + c.id)
            b.setTextPosition(Component.BOTTOM)
            b.putClientProperty("card", c.id)
            b.addActionListener(lambda e, cid=c.id: self._toggle(cid))
            self.slots.append(b)
            grid.add(b)
        f.add(grid)

        def saved(_):
            telemetry.deckSaved()
            session.refreshUser(lambda: ui.later(lambda: ui.toast("Deck saved")), ui.failed)

        self.save.addActionListener(
            lambda e: api.game().saveDeck(DeckDto(ArrayList(self.deck)), Net.to(saved, ui.failed)))
        f.add(self.save)
        self._refresh()
        f.show()

    def _toggle(self, cardId):
        if cardId in self.deck:
            self.deck.remove(cardId)
        elif len(self.deck) < Deck.SIZE:
            self.deck.append(cardId)
        else:
            ui.toast("A deck holds %d cards. Take one out first." % Deck.SIZE)
        self._refresh()

    def _refresh(self):
        cost = 0
        for cardId in self.deck:
            cost += Cards.get(cardId).cost
        for b in self.slots:
            b.setUIID("CardSlotSelected" if b.getClientProperty("card") in self.deck else "CardSlot")
        if not self.deck:
            avg = "-"
        else:
            tenths = cost * 10 // len(self.deck)
            avg = "%d.%d" % (tenths // 10, tenths % 10)
        self.summary.setText("%d / %d cards   average elixir %s" % (len(self.deck), Deck.SIZE, avg))
        self.save.setEnabled(Cards.isValidDeck(self.deck))
        form = self.summary.getComponentForm()
        if form is not None:
            form.revalidate()
