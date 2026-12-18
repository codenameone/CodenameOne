"""The poker face trainer: a cash game where the five characters can see you.
The front camera watches your face, ``FaceTellAnalyzer`` learns what it does
when the cards are good, and the bots get that read every time they decide --
so a twitch over pocket aces really does cost the pot.

Nothing leaves the phone: frames are reduced to a handful of numbers on the
device and dropped. Without a camera, or without consent, the session still
plays and simply has no grade."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, CN, Component, Container, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.tells.poker import Equity, SeededRandom
from java.java.lang import System

from tells.play import art
from tells.play import table as tb
from tells.trainer import facetellanalyzer as fta
from tells.trainer.camerafacefeed import CameraFaceFeed
from tells.ui import ui
from tells.ui.playform import PlayForm, stat

_feedOverride = None


def create(seed, cardBack, outcome):
    f = _feedOverride if _feedOverride is not None else CameraFaceFeed()
    return TrainerForm(seed, cardBack, outcome, f)


def setFeedForTests(feed):
    """Tests hand the trainer a scripted face instead of the camera."""
    global _feedOverride
    _feedOverride = feed


def _note(text):
    """A centered paragraph for a sheet."""
    lbl = SpanLabel(text, "SheetNote")
    lbl.setTextBlockAlign(Component.CENTER)
    return lbl


class TrainerForm(PlayForm):
    def __init__(self, seed, cardBack, outcome, feed):
        super().__init__(tb.TRAINER, seed, cardBack, outcome)
        self._feed = feed
        self._analyzer = fta.FaceTellAnalyzer()
        self._random = SeededRandom(seed ^ 0x5eed)
        self._watching = False
        self._preview = None
        self._handSeen = -1
        self.getTable().setTellSource(lambda hand: self._analyzer.read() if self._watching else None)
        self.hud.setOverlay(self._paintMeter)

        def shown(e):
            if not self._watching and self._preview is None:
                self.view.pause()
                self._consent()
        self.addShowListener(shown)

    def getAnalyzer(self):
        return self._analyzer

    def _consent(self):
        card = Container(BoxLayout.y(), "Sheet")
        card.add(Label("POKER FACE TRAINER", "Eyebrow"))
        can = self._feed.isAvailable()
        card.add(Label("Mind if I watch?" if can else "Playing blind", "SheetTitle"))
        if can:
            card.add(_note("The table watches your face through the front camera, and the bots "
                           "play whatever it gives away."))
            card.add(_note("Every frame stays on this phone: it becomes a few numbers and is thrown "
                           "away. Nothing is recorded or sent. Sit still for a moment first, so it "
                           "learns your calm face."))
            yes = Button("Watch me", "SheetPrimary")
            yes.setName("trainerCamera")
            yes.addActionListener(lambda e: self._begin(True))
            card.add(yes)
        else:
            card.add(_note("No camera here, so the bots play blind and there is no grade."))
        no = Button("Play without the camera" if can else "Play anyway", "SheetLink" if can else "SheetPrimary")
        no.setName("trainerNoCamera")
        no.addActionListener(lambda e: self._begin(False))
        card.add(no)
        self.showOverlay(card)

    def _begin(self, camera):
        self.hideOverlay()
        if camera:
            self._watching = True
            analyzer = self._analyzer
            self._feed.start(lambda s: analyzer.sample(s, System.currentTimeMillis()))
            if not self._feed.isAvailable():
                # The camera would not open after all: play on without it
                # rather than "learning your calm face" forever.
                self._watching = False
                ui.toast("The camera is not available. Playing without it.")
                self._begin(False)
                return
            self._preview = self._feed.preview()
            if self._preview is not None:
                corner = FlowLayout.encloseIn(self._preview)
                self.layers.add(BorderLayout.west(BoxLayout.encloseY(Label(" "), corner)))
                self.layers.revalidate()
        else:
            self._preview = Label()
        self.view.resume()

    def yourTurn(self, hand):
        """Each decision is a moment worth watching: the first look at the
        hole cards, and every bet you face after."""
        if self._watching:
            hole = hand.hole(tb.YOU)
            board = hand.board()
            opponents = 0
            for i in range(1, hand.seats()):
                if hand.isLive(i):
                    opponents += 1
            strength = Equity.estimate(hole, board, max(1, opponents), 120, self._random)
            hid = self.getTable().hands
            cards = str(hole[0]) + " " + str(hole[1])
            if self._handSeen != hid:
                self._handSeen = hid
                label = "your first look at " + cards
            elif hand.toCall() > 0:
                label = "facing " + str(hand.toCall()) + " with " + cards
            else:
                streets = ["preflop", "flop", "turn", "river", "showdown"]
                st = min(len(streets) - 1, hand.street().ordinal())
                label = "the " + streets[st] + " with " + cards
            self._analyzer.moment(label, strength, System.currentTimeMillis())
        super().yourTurn(hand)

    def sessionOver(self, table):
        table.faceScore = self._analyzer.composure() if self._watching else 0
        super().sessionOver(table)

    def extraResult(self, card, t):
        if not self._watching:
            card.add(_note("No camera, so no grade this time."))
            return
        c = self._analyzer.composure()
        row = Container(GridLayout(1, 2), "StatRow")
        row.add(stat(fta.grade(c), "POKER FACE"))
        row.add(stat(str(c), "COMPOSURE"))
        card.add(row)
        worst = self._analyzer.worst()
        line = None
        if worst is not None and worst.size > 2.2:
            line = "Your biggest tell: " + worst.label
        elif self._analyzer.reactionCount() > 0:
            line = "Stone cold. The bots learned nothing."
        if line is not None:
            card.add(_note(line))

    def stopTable(self):
        self._feed.stop()
        super().stopTable()

    def _paintMeter(self, g, width, height):
        """The meter in the corner: the grade so far, or what the camera needs."""
        if not self._watching:
            return
        a = self._analyzer
        f = art.body(2.8)
        g.setFont(f)
        if a.isLookingAway():
            text = "Look at the table!"
            color = art.DANGER
        elif not a.isCalibrated():
            text = "Learning your calm face..."
            color = art.MUTED
        else:
            c = a.composure()
            text = "Poker face " + fta.grade(c)
            color = art.GOOD if c >= 76 else art.GOLD if c >= 60 else art.DANGER
        pad = CN.convertToPixels(1.5)
        w = f.stringWidth(text) + pad * 2
        x = width - w - pad
        y = CN.convertToPixels(9.0)
        g.setColor(0x000000)
        g.setAlpha(150)
        g.fillRoundRect(x, y, w, f.getHeight() + pad, 18, 18)
        g.setAlpha(255)
        g.setColor(color)
        g.drawString(text, x + pad, y + pad // 2)
