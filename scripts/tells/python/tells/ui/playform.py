"""A session at a table on this phone: the ``TableView`` filling the screen,
the ``Hud`` over it, the action bar when it is your turn, and the card that
comes up when the session ends."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Form, Label, Slider
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.tells.api import ScoreBounds
from java.com.codenameone.examples.tells.poker import ActionType
from java.java.lang import System

from tells.play import hud as hudmod
from tells.play import sfx, venue
from tells.play import table as tb
from tells.play.hud import Hud
from tells.play.localdriver import LocalDriver
from tells.play.tableview import TableView
from tells.ui import ui


def stat(value, caption):
    """One figure over its caption, for the stats row."""
    return BoxLayout.encloseY(Label(value, "StatValue"), Label(caption, "StatLabel"))


class ActionBar(Container):
    """Fold, check or call, raise: shown when it is your turn, with a slider
    for the raise and the three sizes people actually use. ``send`` is a
    callable ``(type, raiseTo)`` answering False if the table refused it."""

    def __init__(self, send):
        super().__init__(BoxLayout.y(), "ActionBar")
        self._send = send
        self._fold = Button("Fold", "ActFold")
        self._call = Button("Check", "ActCall")
        self._raise = Button("Raise", "ActRaise")
        self._amount = Slider()
        self._sizes = Container(GridLayout(1, 3))
        self._toCall = 0
        self._min = 0
        self._max = 0
        self._already = 0
        self._potSize = 0
        self._fold.setName("fold")
        self._call.setName("call")
        self._raise.setName("raise")
        self._amount.setName("raiseAmount")
        self._amount.setEditable(True)
        self._amount.setRenderValueOnTop(False)
        self._amount.addDataChangedListener(lambda type_, index: self._raise.setText(self._raiseText(self.value())))
        minB = Button("Min", "ActSize")
        potB = Button("Pot", "ActSize")
        allB = Button("All in", "ActSize")
        allB.setName("allIn")
        potB.setName("potSize")
        minB.addActionListener(lambda e: self.setValue(self._min))
        allB.addActionListener(lambda e: self.setValue(self._max))
        potB.addActionListener(lambda e: self.setValue(self._potSize))
        self._sizes.add(minB).add(potB).add(allB)

        def fold(e):
            if self._send(ActionType.CHECK if self._toCall == 0 else ActionType.FOLD, 0):
                self.hide()

        def call(e):
            if self._send(ActionType.CHECK if self._toCall == 0 else ActionType.CALL, 0):
                self.hide()

        def raise_(e):
            if self._send(ActionType.RAISE, self.value()):
                self.hide()
        self._fold.addActionListener(fold)
        self._call.addActionListener(call)
        self._raise.addActionListener(raise_)
        # Two rows: the raise sizing on one line, the three answers under it.
        self.add(BorderLayout.centerEastWest(self._amount, self._sizes, None)).add(
            GridLayout.encloseIn(3, self._fold, self._call, self._raise))
        self.setVisible(False)

    def show(self, toCall, canRaise, mn, mx, pot, stack, already):
        self._toCall = toCall
        self._min = mn
        self._max = mx
        self._already = already
        # A pot-sized raise: call, then raise by the pot after calling.
        self._potSize = max(mn, min(mx, already + toCall * 2 + pot))
        self._fold.setText("Check" if toCall == 0 else "Fold")
        self._fold.setUIID("ActCall" if toCall == 0 else "ActFold")
        if toCall == 0:
            self._call.setText("Check")
        else:
            self._call.setText(("All in " if toCall >= stack else "Call ") + hudmod.format(toCall))
        self._call.setVisible(toCall > 0)
        self._raise.setVisible(canRaise)
        self._amount.setVisible(canRaise and mx > mn)
        self._sizes.setVisible(canRaise)
        if canRaise:
            self._amount.setMinValue(0)
            self._amount.setMaxValue(1000)
            self.setValue(mn)
        self.setVisible(True)
        self.getParent().revalidate()

    def hide(self):
        if self.isVisible():
            self.setVisible(False)
            if self.getParent() is not None:
                self.getParent().revalidate()

    def value(self):
        """The raise as a street total, snapped to the big blind's chips."""
        if self._max <= self._min:
            return self._max
        v = self._min + (self._max - self._min) * self._amount.getProgress() // 1000
        return self._max if v >= self._max - 1 else v

    def setValue(self, v):
        clamped = max(self._min, min(self._max, v))
        self._amount.setProgress(1000 if self._max <= self._min
                                 else (clamped - self._min) * 1000 // (self._max - self._min))
        self._raise.setText(self._raiseText(clamped))

    def _raiseText(self, v):
        if v >= self._max:
            word = "All in "
        elif self._already == 0 and self._toCall == 0:
            word = "Bet "
        else:
            word = "Raise "
        return word + hudmod.format(v)


class PlayForm(Form):
    """``outcome`` -- told how a session ended, to submit it and move on --
    is a callable ``(table, form)``. The form is the local driver's screen:
    ``yourTurn``, ``handOver`` and ``sessionOver`` are implemented by name."""

    def __init__(self, mode, seed, cardBack, outcome):
        super().__init__(BorderLayout())
        self.setName("play")
        self.mode = mode
        self._outcome = outcome
        self._overlay = None
        # The band under the table that holds the action bar on a phone;
        # None on a desktop.
        self._barBand = None
        self.setUIID("Form")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        self.getToolbar().setUIID("Container")
        table = tb.Table(mode, seed)
        self.view = TableView(venue.forMode(mode, seed), cardBack)
        self.hud = Hud(self.view)
        self._driver = LocalDriver(table, self.view, self)
        self.view.setFrameListener(lambda: CN.callSerially(self._frame))
        pause = Button("", "HudButton")
        pause.setName("pause")
        FontImage.setMaterialIcon(pause, FontImage.MATERIAL_PAUSE, 4.0)
        pause.addActionListener(lambda e: self._pause())
        self._bar = ActionBar(lambda type_, raiseTo: self._driver.act(type_, raiseTo))
        self.layers = Container(LayeredLayout())
        self.layers.add(self.view).add(self.hud)
        self.layers.add(FlowLayout.encloseRight(pause))
        # On a phone the bar gets a band of its own under the table, so the
        # camera frames the table above it and the bar never covers your seat
        # plate. A desktop window is wide: the table leaves the floor under
        # it empty, and the bar floats there instead of taking a band.
        self.add(BorderLayout.CENTER, self.layers)
        if CN.isDesktop():
            self.layers.add(BorderLayout.south(ui.capped(self._bar, 130)))
        else:
            self._barBand = ui.capped(self._bar, 130)
            self.add(BorderLayout.SOUTH, self._barBand)
        self.hud.banner(self.view.getVenue().name)
        self.addShowListener(lambda e: self.view.start())

    def getTable(self):
        return self._driver.getTable()

    def getTableView(self):
        return self.view

    def getDriver(self):
        return self._driver

    def _frame(self):
        t = self._driver.getTable()
        lv = t.level()
        self.hud.setTop("Blinds " + str(lv.smallBlind()) + "/" + str(lv.bigBlind())
                        + "   Hand " + str(max(1, t.hands))
                        + (" of " + str(tb.DAILY_HANDS) if self.mode == tb.DAILY else ""))
        self.hud.repaint()

    # ---- the driver's screen -----------------------------------------------

    def yourTurn(self, hand):
        toCall = hand.toCall()
        canRaise = hand.canRaise()
        mn = hand.minRaiseTo() if canRaise else 0
        mx = hand.maxRaiseTo() if canRaise else 0
        pot = hand.potTotal()
        stack = hand.stack(tb.YOU)
        already = hand.streetBet(tb.YOU)
        CN.callSerially(lambda: self._bar.show(toCall, canRaise, mn, mx, pot, stack, already))

    def handOver(self, hand):
        CN.callSerially(lambda: self._bar.hide())

    def sessionOver(self, table):
        def over():
            self._bar.hide()
            if self._outcome is not None:
                self._outcome(table, self)
            else:
                self.showOver(table, None)
        CN.callSerially(over)

    # ---- the result ----------------------------------------------------------

    def showOver(self, t, note):
        """The end-of-session sheet: what you walked away with, how that
        compares to the buy-in, three numbers worth knowing, and the way on."""
        from tells.ui import nav, runs
        # The bar is done for this session: give its band back to the table,
        # so the result sheet has the whole height and is never cut short.
        if self._barBand is not None and not self._barBand.isHidden():
            self._barBand.setHidden(True)
            self.revalidate()
        card = Container(BoxLayout.y(), "Sheet")
        score = t.score()
        if score == 0:
            title = "Busted"
        elif score >= tb.SEATS * ScoreBounds.STARTING_STACK:
            title = "You own this table"
        else:
            title = "Cashed out"
        card.add(Label("TRAINING COMPLETE" if self.mode == tb.TRAINER else "SESSION OVER", "Eyebrow"))
        card.add(Label(title, "SheetTitle"))
        number = Label(hudmod.format(0), "ResultNumber")
        card.add(number)
        card.add(Label("chips", "ResultUnit"))
        delta = score - ScoreBounds.STARTING_STACK
        if delta == 0:
            text = "Even with the buy-in"
        else:
            text = ("+" if delta > 0 else "-") + hudmod.format(abs(delta)) + " on the buy-in"
        pill = Label(text, "DeltaUp" if delta > 0 else "DeltaDown" if delta < 0 else "DeltaEven")
        card.add(FlowLayout.encloseCenter(pill))
        stats = Container(GridLayout(1, 3), "StatRow")
        stats.add(stat(str(t.hands), "HAND" if t.hands == 1 else "HANDS"))
        stats.add(stat(str(t.wins), "WON"))
        stats.add(stat(hudmod.format(t.biggestPot) if t.biggestPot > 0 else "-", "BEST POT"))
        card.add(stats)
        self.extraResult(card, t)
        if note is not None:
            n = SpanLabel(note, "SheetNote")
            n.setTextBlockAlign(Component.CENTER)
            card.add(n)
        again = Button("Deal again", "SheetPrimary")
        again.setName("again")

        def doAgain(e):
            # The next run is a new form; this one's loop (and, in the
            # trainer, its camera) must not keep running behind it.
            self.stopTable()
            runs.play(self.mode)
        again.addActionListener(doAgain)
        home = Button("Back to lobby", "SheetLink")
        home.setName("menuFromResult")

        def doHome(e):
            self.stopTable()
            nav.home()
        home.addActionListener(doHome)
        card.add(again).add(home)
        self.showOverlay(card)
        self._countUp(number, score)

    def _countUp(self, number, target):
        """Rolls the label up to ``target`` over about a second, fast then slow."""
        start = System.currentTimeMillis()
        timer = [None]

        def tick():
            k = min(1.0, (System.currentTimeMillis() - start) / 1100.0)
            eased = 1 - (1 - k) * (1 - k) * (1 - k)
            number.setText(hudmod.format(int(target * eased)))
            number.getParent().revalidateLater()
            if k >= 1 and timer[0] is not None:
                timer[0].cancel()
        timer[0] = UITimer.timer(16, True, self, tick)

    def extraResult(self, card, t):
        """Room for a subclass's line on the result card (the trainer's grade)."""
        pass

    def stopTable(self):
        """Stops the frame loop and anything the subclass started."""
        self.view.stop()

    def _pause(self):
        driver = self._driver
        view = self.view
        if self._overlay is not None or driver.getTable().over:
            return
        view.pause()
        card = Container(BoxLayout.y(), "Sheet")
        card.add(Label("PAUSED", "Eyebrow"))
        card.add(Label("Taking a breather", "SheetTitle"))
        resume = Button("Back to the table", "SheetPrimary")
        resume.setName("resume")

        def doResume(e):
            self.hideOverlay()
            view.resume()
        resume.addActionListener(doResume)
        sound = Button("Sound on" if sfx.isMuted() else "Sound off", "SheetSecondary")

        def toggleSound(e):
            sfx.setMuted(not sfx.isMuted())
            sound.setText("Sound on" if sfx.isMuted() else "Sound off")
        sound.addActionListener(toggleSound)
        cash = Button("Cash out", "SheetLink")
        cash.setName("cashOut")

        def doCash(e):
            self.hideOverlay()
            view.resume()
            view.post(lambda: driver.getTable().cashOut())
        cash.addActionListener(doCash)
        card.add(resume).add(sound).add(cash)
        self.showOverlay(card)

    def showOverlay(self, card):
        """An in-form overlay rather than a Dialog: a dialog over a GPU view
        paints grey on some ports, and this keeps the table visible behind it."""
        self.hideOverlay()
        self._overlay = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim")
        self._overlay.add(BorderLayout.CENTER, ui.capped(card, 110))
        self.layers.add(self._overlay)
        self.layers.revalidate()
        # The sheet rises into place over the dimmed table.
        card.setY(card.getY() + CN.convertToPixels(24.0))
        self._overlay.animateLayout(380)

    def hideOverlay(self):
        if self._overlay is not None:
            self._overlay.remove()
            self._overlay = None
            self.layers.revalidate()

    def onShowCompleted(self):
        super().onShowCompleted()
        sfx.play(sfx.DEAL)
