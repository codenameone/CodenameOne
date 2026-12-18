"""A battle: the arena (``BattleView``, ``com.codename1.gaming``) with
ordinary Codename One widgets around it -- the hand, the elixir meter, the
clock and the emotes. The arena is drawn by the GPU; the widgets are styled by
``theme.css``. Both are the same app, laid out by the same form.

The same screen plays practice, online and spectated battles; only the driver
differs."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, CN, Component, Container, Dialog, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.skirmish.rules import Deck, Match
from java.java.lang import System

from skirmish.battle.battleview import BattleView
from skirmish.battle.driver import MissionDriver, OnlineDriver, PracticeDriver
from skirmish.engage import telemetry
from skirmish.net import session
from skirmish.ui import cardart, nav, resultform, signinform, ui
from skirmish.ui.elixirbar import ElixirBar

_EMOTES = ["GG", "Wow!", "Oops", "Thanks"]


def practice():
    """Offline against the bot, with the player's saved deck when signed
    in."""
    deck = Deck.starter()
    if session.user() is not None and session.user().deck() is not None \
            and session.user().deck().size() == Deck.SIZE:
        deck = list(session.user().deck())
    BattleForm(PracticeDriver(System.currentTimeMillis(), deck), "practice").begin()


def tutorial(driver):
    """The training battle. Not shown yet: the lesson attaches itself
    first."""
    return BattleForm(driver, "tutorial")


def mission(driver, end):
    """A Forge mission, its story told over the battle. ``end`` has
    finished(driver) and left(driver): the caller scores it and decides where
    the player goes next."""
    f = BattleForm(driver, "mission")
    f._missionEnd = end
    driver.setListener(f)
    f.begin()
    return f


def online(driver, spectator):
    f = BattleForm(driver, "spectate" if spectator else "online")
    driver.setListener(f)
    f.begin()
    return f


class BattleForm:
    def __init__(self, driver, mode):
        self._driver = driver
        self._mode = mode
        self._view = BattleView(driver)
        self._view.setName("arena")
        self._view.setHud(self)
        self._hand = [None] * Deck.HAND
        self._shown = [None] * Deck.HAND
        self._next = Label("", "NextCard")
        self._elixir = ElixirBar()
        self._elixirCount = Label("5", "ElixirCount")
        self._clock = Label("3:00", "BattleClock")
        self._myCrowns = Label("0", "CrownsBlue")
        self._theirCrowns = Label("0", "CrownsRed")
        self._overlay = Container(BorderLayout())
        self._cardsPlayed = 0
        self._over = False
        self._coach = None
        self._missionEnd = None
        self._form = Form(BorderLayout())
        form = self._form
        form.setName("battle")
        form.setUIID("BattleForm")
        form.getToolbar().hideToolbar()
        form.add(BorderLayout.NORTH, self._top())
        self._overlay.setUIID("Container")
        center = Container(LayeredLayout())
        center.add(self._view).add(self._overlay)
        form.add(BorderLayout.CENTER, center)
        if driver.interactive():
            form.add(BorderLayout.SOUTH, self._bottom())
        telemetry.screen("battle")
        telemetry.battleStarted(mode)

    def setCoach(self, coach):
        self._coach = coach

    def begin(self):
        self._show()

    def form(self):
        return self._form

    def view(self):
        return self._view

    def driver(self):
        return self._driver

    def elixirBar(self):
        return self._elixir

    def slotOf(self, card):
        """The hand slot showing ``card``, or None when it is not in the
        hand."""
        for i in range(len(self._hand)):
            if self._hand[i] is not None and card == self._shown[i]:
                return self._hand[i]
        return None

    def abandon(self):
        """Leaves the battle without a result."""
        if self._over:
            return
        self._over = True
        self._view.stop()
        self._driver.dispose()
        self._leaveTo()

    def _say(self, step):
        """One line of a mission's story, in the mentor's bubble at the top
        of the field. A line that stops the clock waits for "Next"."""
        overlay = self._overlay
        overlay.removeAll()
        bubble = Container(BorderLayout())
        bubble.setUIID("CoachBubble")
        speaker = cardart.MENTOR if step.speaker is None or step.speaker == "elda" else step.speaker
        bubble.add(BorderLayout.WEST, Label(cardart.face(speaker, CN.convertToPixels(11)), "Container"))
        text = SpanLabel(step.text)
        text.setTextUIID("CoachText")
        bubble.add(BorderLayout.CENTER, text)
        if step.freeze:
            def nxt(e):
                overlay.removeAll()
                overlay.revalidate()
                self._driver.resume()

            bubble.add(BorderLayout.SOUTH, FlowLayout.encloseRight(ui.button("Next", "StoneButton", "mission-next", nxt)))
        else:
            def fade():
                if overlay.contains(bubble):
                    overlay.removeAll()
                    overlay.revalidate()

            UITimer.timer(4000, False, self._form, fade)
        overlay.add(BorderLayout.NORTH, bubble)
        overlay.revalidate()

    # The mission driver's listener.
    def say(self, step):
        self._say(step)

    def _show(self):
        self._form.show()
        self._view.start()

    def _top(self):
        names = Container(BorderLayout())
        names.setUIID("BattleTop")
        # Clear of the notch and the rounded corners; the arena below it can
        # run to the edges, but nothing a player reads or presses may.
        names.setSafeArea(True)
        driver = self._driver
        them = Label(driver.name(1 - driver.me()), "EnemyName")
        us = Label(driver.name(driver.me()), "PlayerName")
        names.add(BorderLayout.WEST, BoxLayout.encloseY(them, us))
        self._clock.setName("clock")
        leave = ui.button("", "BattleMenu", "leave", lambda e: self._confirmLeave())
        leave.setMaterialIcon(FontImage.MATERIAL_CLOSE)
        names.add(BorderLayout.CENTER, FlowLayout.encloseCenterMiddle(self._clock))
        names.add(BorderLayout.EAST, BoxLayout.encloseX(BoxLayout.encloseY(self._theirCrowns, self._myCrowns), leave))
        return names

    def _bottom(self):
        cards = Container(GridLayout(1, Deck.HAND + 1))
        cards.setUIID("Hand")
        for i in range(Deck.HAND):
            b = Button("", "CardSlot")
            b.setName("card%d" % i)
            b.setTextPosition(Component.BOTTOM)
            # Choosing on press, not on release, is what lets a drag start on
            # the card and end on the field.
            b.addPointerPressedListener(lambda e, slot=i: self._choose(slot))
            self._hand[i] = b
            cards.add(b)
        cards.add(BoxLayout.encloseY(Label("Next", "NextLabel"), self._next))
        meter = Container(BorderLayout())
        meter.setUIID("ElixirRow")
        meter.add(BorderLayout.WEST, self._elixirCount).add(BorderLayout.CENTER, self._elixir)
        south = BoxLayout.encloseY(meter, cards)
        driver = self._driver
        if isinstance(driver, OnlineDriver):
            emotes = Container(GridLayout(1, len(_EMOTES)))
            for eid in _EMOTES:
                emotes.add(ui.button(eid, "EmoteButton", "emote-" + eid, lambda e, x=eid: driver.emote(x)))
            south.add(emotes)
        south.setUIID("BattleBottom")
        # Above the home indicator, where a press would be taken for a swipe.
        south.setSafeArea(True)
        return south

    def _choose(self, slot):
        card = self._shown[slot]
        if card is None or self._over or (self._coach is not None and not self._coach.mayChoose(card)):
            return
        self._view.select(card)
        for i in range(len(self._hand)):
            self._hand[i].setUIID("CardSlotSelected" if i == slot else "CardSlot")
        self._form.revalidate()
        if self._coach is not None:
            self._coach.chose(card)

    # The BattleView's hud.
    def ticked(self, m):
        driver = self._driver
        me = m.player(driver.me())
        changed = False
        hand = self._hand
        cardSet = driver.match().cards()
        for i in range(Deck.HAND):
            if hand[0] is None:
                break
            card = me.hand(i)
            if card is not None and card != self._shown[i]:
                self._shown[i] = card
                size = min(CN.convertToPixels(13), CN.getDisplayWidth() // (Deck.HAND + 2))
                hand[i].setIcon(cardart.card(card, size))
                hand[i].setText("")
                hand[i].setUIID("CardSlotSelected" if card == self._view.selected() else "CardSlot")
                changed = True
            if card is not None:
                affordable = me.wholeElixir() >= cardSet.get(card).cost
                if hand[i].isEnabled() != affordable:
                    hand[i].setEnabled(affordable)
                    changed = True
        if hand[0] is not None and me.next() is not None:
            self._next.setIcon(cardart.card(me.next(), CN.convertToPixels(7), False))
        self._elixir.setElixir(me.elixir())
        self._elixirCount.setText(str(me.wholeElixir()))
        s = m.secondsLeft()
        clock = "%d:%s%d" % (s // 60, "0" if s % 60 < 10 else "", s % 60)
        self._clock.setText("OT " + clock if m.isOvertime() else clock)
        self._clock.setUIID("BattleClockHot" if m.isDoubleElixir() else "BattleClock")
        self._myCrowns.setText(str(m.player(driver.me()).crowns()))
        self._theirCrowns.setText(str(m.player(1 - driver.me()).crowns()))
        if changed:
            self._form.revalidate()

    def placed(self, card):
        self._cardsPlayed += 1
        telemetry.cardPlayed(card)
        self._view.select(None)
        for b in self._hand:
            if b is not None:
                b.setUIID("CardSlot")
        if self._coach is not None:
            self._coach.placed(card)

    def ended(self, *args):
        """Two callers: the view, once the simulation is over -- practice
        ends here, online the server's word on the result is awaited -- and
        the online driver, with that word: ``ended(result, crowns0, crowns1,
        trophies, coins, matchId)``."""
        if len(args) == 1:
            self._simulationEnded(args[0])
        else:
            self._serverEnded(*args)

    def _outcome(self, m):
        return 1 if m.result() == self._driver.me() else 0 if m.result() == Match.DRAW else -1

    def _simulationEnded(self, m):
        driver = self._driver
        if self._coach is not None:
            self._over = True
            self._view.stop()
            telemetry.battleEnded(self._mode, self._outcome(m), m.tick() // Match.TICKS_PER_SECOND, self._cardsPlayed)
            driver.dispose()
            self._coach.finished(0 if m.result() == driver.me() else 1)
            return
        if isinstance(driver, MissionDriver):
            self._over = True
            telemetry.battleEnded(self._mode, self._outcome(m), m.tick() // Match.TICKS_PER_SECOND, self._cardsPlayed)
            if self._view.finaleRunning():
                def done():
                    self._view.stop()
                    self._missionEnd.finished(driver)
                UITimer.timer(1800, False, self._form, done)
            else:
                self._view.stop()
                self._missionEnd.finished(driver)
            return
        if isinstance(driver, PracticeDriver):
            self._over = True
            self._finish(m.result(), m.player(0).crowns(), m.player(1).crowns(), 0, 0, None, driver.replay(), m.tick())

    def _serverEnded(self, result, crowns0, crowns1, trophies, coins, matchId):
        self._over = True
        if self._view.finaleRunning():
            # Let the finishing camera sweep land before the result screen.
            UITimer.timer(200, False, self._form,
                          lambda: self._serverEnded(result, crowns0, crowns1, trophies, coins, matchId))
            return
        self._finish(result, crowns0, crowns1, trophies, coins, matchId, None, self._driver.match().tick())

    def _finish(self, result, c0, c1, trophies, coins, matchId, replay, ticks):
        self._view.stop()
        driver = self._driver
        me = driver.me()
        outcome = 0 if result == Match.DRAW else 1 if result == me else -1
        telemetry.battleEnded(self._mode, outcome, ticks // Match.TICKS_PER_SECOND, self._cardsPlayed)
        resultform.show(resultform.Outcome(self._mode, outcome, c0 if me == 0 else c1, c1 if me == 0 else c0,
                                           trophies, coins, matchId, replay, driver.name(0), driver.name(1), me))
        driver.dispose()

    def emote(self, seat, eid):
        mine = seat == self._driver.me()
        bubble = Label(eid, "EmoteMine" if mine else "EmoteTheirs")
        overlay = self._overlay
        overlay.add(BorderLayout.SOUTH if mine else BorderLayout.NORTH, FlowLayout.encloseCenter(bubble))
        overlay.revalidate()
        holder = bubble.getParent()

        def gone():
            overlay.removeComponent(holder)
            overlay.revalidate()

        UITimer.timer(2000, False, self._form, gone)

    def lost(self):
        if self._over:
            return
        self._over = True
        self._view.stop()
        self._driver.dispose()
        Dialog.show("Connection lost", "The connection to the battle was lost.", "OK", None)
        self._leaveTo()

    def _confirmLeave(self):
        if self._over:
            return
        driver = self._driver
        if self._coach is not None:
            if Dialog.show("Leave training?", "You can replay it any time from \"How to play\".", "Leave", "Stay"):
                self._coach.stop()
                self.abandon()
            return
        if self._missionEnd is not None:
            if Dialog.show("Leave the mission?", "You can try it again any time.", "Leave", "Stay"):
                self._over = True
                self._view.stop()
                driver.dispose()
                self._missionEnd.left(driver)
            return
        sure = (not isinstance(driver, OnlineDriver) or not driver.interactive()
                or Dialog.show("Leave the battle?", "Leaving counts as a loss.", "Leave", "Stay"))
        if not sure:
            return
        self._over = True
        self._view.stop()
        if isinstance(driver, OnlineDriver):
            driver.leave()
        driver.dispose()
        self._leaveTo()

    def _leaveTo(self):
        if session.user() is None:
            signinform.show()
        elif not self._driver.interactive() and session.user().admin():
            nav.adminConsole()
        else:
            nav.home()
