"""The training battle's lesson: a mentor in a speech bubble, and a finger
that shows exactly where to tap and where to drag.

The lesson is a list of steps. A step says something, points at something (a
card in the hand, the elixir bar, a spot on the field) and waits for one
thing: a tap on "Next", a card being picked, a card being placed, or time
passing. Time stands still while the mentor talks, so nothing happens behind
the player's back."""
import math

from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, CN, Component, Container, Dialog, FontImage, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import Style
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.skirmish.rules import Arena, Cards
from java.java.lang import System

from skirmish.battle.driver import TutorialDriver
from skirmish.engage import telemetry
from skirmish.net import api
from skirmish.ui import cardart, nav, rewards, signinform, ui

TAP = 0
CHOOSE = 1
PLACE = 2
WAIT = 3
FREE = 4
NONE = -1
ELIXIR = -2


class _Step:
    """One step of the lesson."""

    def __init__(self, kind, card, text, hint, targetX, targetY, ticks):
        self.kind = kind
        self.card = card
        self.text = text
        self.hint = hint
        self.targetX = targetX
        self.targetY = targetY
        self.ticks = ticks


def _steps():
    own_left_y = 21 * Arena.TILE
    own_back_y = 24 * Arena.TILE
    c = Arena.CLASSIC
    enemy_tower_y = c.mirrorY(c.princessY())
    troop, ranged, spell = TutorialDriver.TROOP, TutorialDriver.RANGED, TutorialDriver.SPELL
    return [
        _Step(TAP, None, "Welcome to the arena, commander! I am Elda. Let me show you how battles are won.",
              "Tap Next. Skip any time, and replay it from \"How to play\".", NONE, NONE, 0),
        _Step(TAP, None, "Those red towers across the river are your targets. Every tower you topple "
              "wins you a crown, and the most crowns wins the battle.", "Tap Next",
              c.laneX(0), enemy_tower_y, 0),
        _Step(TAP, None, "Cards cost elixir, this purple bar. It refills by itself, so spend it rather "
              "than let it overflow.", "Tap Next", ELIXIR, 0, 0),
        _Step(CHOOSE, troop, "Let's attack! Tap the Squire card to pick it up.",
              "Tap the glowing card", NONE, NONE, 0),
        _Step(PLACE, troop, "Now drag it onto the field by the left bridge. You can only "
              "deploy on your own side of the river.", "Drag to the circle and let go",
              c.laneX(0), own_left_y, 0),
        _Step(WAIT, None, "Watch: troops march over the nearest bridge and attack the first thing in "
              "their way.", "", NONE, NONE, 90),
        _Step(CHOOSE, ranged, "Enemies! Defend with the Twin Archers. Pick them up.",
              "Tap the glowing card", NONE, NONE, 0),
        _Step(PLACE, ranged, "Drop them behind your tower. Archers shoot from a distance, "
              "while your towers shoot too.", "Drag to the circle and let go",
              c.laneX(0), own_back_y, 0),
        _Step(WAIT, None, "Good! Let the elixir build up while your army fights.", "", NONE, NONE, 120),
        _Step(CHOOSE, spell, "Spells can land anywhere on the field. Pick the Fire Orb.",
              "Tap the glowing card", NONE, NONE, 0),
        _Step(PLACE, spell, "Throw it at the red tower!", "Drag onto the tower and let go",
              c.laneX(0), enemy_tower_y, 0),
        _Step(TAP, None, "That's all there is to it: deploy troops, defend your towers, break theirs. "
              "Topple the King's castle in the middle for an instant win. Now finish this battle!",
              "Tap Fight!", NONE, NONE, 0),
        _Step(FREE, None, None, None, NONE, NONE, 0),
    ]


_state = {"active": None, "steps": None}


def _stepList():
    if _state["steps"] is None:
        _state["steps"] = _steps()
    return _state["steps"]


class _Layer(Container):
    """The lesson's layer over the battle. The finger is painted by the layer
    itself, after the bubble, so it is always on top."""

    def __init__(self, tutorial):
        super().__init__(BorderLayout())
        self._tutorial = tutorial

    def calcPreferredSize(self):
        """As big as the battle, so the bubble can sit at either end of
        it."""
        f = self.getComponentForm()
        if f is None:
            return super().calcPreferredSize()
        return Dimension(f.getWidth(), f.getHeight())

    def paint(self, g):
        super().paint(g)
        # The finger reaches the hand below the layer's own bounds.
        cx, cy, cw, ch = g.getClipX(), g.getClipY(), g.getClipWidth(), g.getClipHeight()
        f = self.getComponentForm()
        if f is not None:
            g.setClip(self.getX() - self.getAbsoluteX(), self.getY() - self.getAbsoluteY(), f.getWidth(),
                      f.getHeight())
        self._tutorial._pointer.draw(g, self)
        g.setClip(cx, cy, cw, ch)


def tourState():
    """What the lesson waits for, read by the tour: "next", "free", "wait",
    or the card to pick ("choose:id") or place ("place:id:x:y")."""
    t = _state["active"]
    s = None if t is None else t._current()
    if s is None:
        return "wait"
    if s.kind == TAP:
        return "next"
    if s.kind == FREE:
        return "free"
    if s.kind == CHOOSE:
        return "choose:" + s.card if t.mayChoose(s.card) else "wait"
    if s.kind == PLACE:
        return "place:%s:%d:%d" % (s.card, s.targetX, s.targetY)
    return "wait"


def finishForTour():
    """Ends the lesson as a win: the walkthrough's shortcut past the free
    fight, which otherwise lasts until a king tower falls."""
    t = _state["active"]
    if t is not None:
        t.finished(0)
        _state["active"] = None


def start():
    """The training battle, from the home screen's "How to play" or on a new
    player's first visit."""
    from skirmish.ui import battleform
    telemetry.screen("tutorial")
    d = TutorialDriver()
    f = battleform.tutorial(d)
    t = Tutorial(d, f)
    _state["active"] = t
    f.setCoach(t)
    t._attach(f.form())
    f.begin()
    t._next()


class Tutorial:
    def __init__(self, driver, battle):
        self._driver = driver
        self._battle = battle
        self._pointer = _Pointer(self)
        self._layer = _Layer(self)
        self._bubble = Container(BorderLayout())
        self._top = Container(BoxLayout.y())
        self._step = -1
        self._waitUntil = 0
        self._timer = None

    def _attach(self, f):
        self._bubble.setUIID("CoachBubble")
        self._bubble.setName("coach")
        self._top.setSafeArea(True)
        self._top.add(self._bubble)
        self._layer.add(BorderLayout.NORTH, self._top)
        f.getLayeredPane().add(self._layer)

        def ticker():
            self._tick()
            self._layer.repaint()

        self._timer = UITimer.timer(33, True, f, ticker)

    def _tick(self):
        s = self._current()
        if s is None:
            return
        if s.kind == WAIT and self._driver.match().tick() >= self._waitUntil:
            self._next()

    def _current(self):
        steps = _stepList()
        return steps[self._step] if 0 <= self._step < len(steps) else None

    def _next(self):
        self._step += 1
        s = self._current()
        if s is None:
            return
        if s.kind == CHOOSE and s.card == TutorialDriver.RANGED:
            # The defence lesson needs something to defend against.
            self._driver.enemyAttack()
        if s.kind == FREE:
            self._driver.unleash()
            self._layer.remove()
            self._pointer.target = None
            self._battle.form().revalidate()
            return
        if s.kind == WAIT:
            self._waitUntil = self._driver.match().tick() + s.ticks
        # A card needs the elixir to pay for it. Time runs until it is there,
        # and the mentor says why.
        afford = s.card is None or self._driver.match().player(0).wholeElixir() >= Cards.get(s.card).cost
        self._driver.setPaused(s.kind != WAIT and afford)
        self._say(s, afford)

    def _say(self, s, afford):
        bubble = self._bubble
        bubble.removeAll()
        face = Label(cardart.face(cardart.MENTOR, CN.convertToPixels(12)), "Container")
        bubble.add(BorderLayout.WEST, face)
        words = Container(BoxLayout.y())
        words.add(Label("Elda, your mentor", "CoachName"))
        text = SpanLabel(s.text if afford else "Wait for your elixir to fill up a little...")
        text.setTextUIID("CoachText")
        # Wrapped to the room the bubble really has: left to itself a span
        # label measures its height for a width it does not get.
        text.setPreferredW(CN.getDisplayWidth() - CN.convertToPixels(34))
        text.setName("coachText")
        words.add(text)
        if s.hint and afford:
            words.add(Label(s.hint, "CoachHint"))
        bubble.add(BorderLayout.CENTER, words)
        buttons = Container(BoxLayout.y())
        if s.kind == TAP:
            label = "Fight!" if self._step == len(_stepList()) - 2 else "Next"
            buttons.add(ui.button(label, "ClaimButton", "coachNext", lambda e: self._next()))
        skip = ui.button("Skip", "TutorialSkip", "coachSkip", lambda e: self._skip())
        skip.getAllStyles().setFgColor(0x8a6a3a)
        buttons.add(skip)
        bubble.add(BorderLayout.EAST, buttons)
        self._pointer.target = s
        self._pointer.started = System.currentTimeMillis()
        self._place(s)
        self._battle.form().revalidate()
        # The layered pane is not part of the content the form lays out.
        self._layer.getParent().revalidate()
        if not afford:
            self._waitForElixir(s)

    def _place(self, s):
        """The bubble sits under the battle's top bar, unless what the finger
        points at is up there: then it moves down, above the hand."""
        high = (s.targetX >= 0 and s.card is None) or (s.kind == PLACE and s.targetY < Arena.CLASSIC.riverTop())
        st = self._top.getAllStyles()
        st.setPaddingUnit(Style.UNIT_TYPE_PIXELS)
        formH = self._battle.form().getHeight()
        bar = self._battle.elixirBar()
        below = formH - bar.getAbsoluteY() + CN.convertToPixels(2) if bar.getAbsoluteY() > 0 else CN.convertToPixels(32)
        layer = self._layer
        if high:
            st.setPaddingTop(0)
            st.setPaddingBottom(below)
            layer.removeComponent(self._top)
            layer.add(BorderLayout.SOUTH, self._top)
        else:
            st.setPaddingTop(CN.convertToPixels(9))
            st.setPaddingBottom(0)
            layer.removeComponent(self._top)
            layer.add(BorderLayout.NORTH, self._top)

    def _waitForElixir(self, s):
        """Lets time run until the step's card can be paid for, then holds it
        again and explains the step."""
        at = self._step
        done = [False]

        def run():
            if done[0] or at != self._step:
                return
            if self._driver.match().player(0).wholeElixir() >= Cards.get(s.card).cost:
                done[0] = True
                self._driver.setPaused(True)
                self._say(s, True)

        UITimer.timer(200, True, self._battle.form(), run)

    def mayChoose(self, card):
        """Whether the lesson lets the player pick ``card`` now."""
        s = self._current()
        if s is None or s.kind == FREE:
            return True
        return ((s.kind == CHOOSE or s.kind == PLACE) and card == s.card
                and self._driver.match().player(0).wholeElixir() >= Cards.get(card).cost)

    def chose(self, card):
        s = self._current()
        if s is not None and s.kind == CHOOSE and card == s.card:
            self._next()

    def placed(self, card):
        s = self._current()
        if s is not None and s.kind == PLACE and card == s.card:
            self._next()

    def active(self):
        s = self._current()
        return s is not None and s.kind != FREE

    def _skip(self):
        """No "are you sure": the bubble says the lesson can be replayed from
        "How to play", and a player who skips knows what they want."""
        self.stop()
        self._battle.abandon()

    def stop(self):
        if self._timer is not None:
            self._timer.cancel()
            self._timer = None

    def finished(self, result):
        """The battle is over. A signed-in player is paid for finishing it
        once."""
        from skirmish.net import session
        self.stop()
        title = "Training complete!" if result == 0 else "Good try!"
        if session.user() is None:
            Dialog.show(title, "Create an account to keep your progress and earn rewards.", "OK", None)
            signinform.show()
            return

        def paid(r):
            ui.later(lambda: rewards.show(r, lambda: rewards.refresh(nav.home)))

        api.progress().tutorialDone(Net.to(paid, lambda s, m: ui.later(nav.home)))


class _Pointer:
    """The finger and the glow around what it points at. Painted by the layer
    rather than being a component of its own, so it never takes a touch: the
    card and the field under it must still get them."""

    def __init__(self, tutorial):
        self._tutorial = tutorial
        self.target = None
        self.started = 0
        self._finger = None
        self._shadow = None
        self._on = None

    def draw(self, g, host):
        self._on = host
        self._paint(g)

    def _paint(self, g):
        s = self.target
        if s is None or s.kind == WAIT:
            return
        battle = self._tutorial._battle
        if self._finger is None:
            from java.com.codename1.ui.plaf import Style as St
            st = St()
            st.setFgColor(0xffffff)
            st.setBgTransparency(0)
            self._finger = FontImage.createMaterial(FontImage.MATERIAL_TOUCH_APP, st, 9)
            sh = St(st)
            sh.setFgColor(0x000000)
            self._shadow = FontImage.createMaterial(FontImage.MATERIAL_TOUCH_APP, sh, 9)
        g.setAntiAliased(True)
        now = System.currentTimeMillis() - self.started
        card = None if s.card is None else self._center(battle.slotOf(s.card))
        spot = self._spot(s)
        on = self._on
        if s.kind == PLACE and card is not None and spot is not None:
            self._ring(g, spot[0], spot[1], now, 0xffd34d)
            # Press on the card, slide to the spot, let go, and again.
            t = (now % 1800) / 1800.0
            k = 0.0 if t < 0.2 else 1.0 if t > 0.8 else (t - 0.2) / 0.6
            k = k * k * (3.0 - 2.0 * k)
            x = card[0] + int(round((spot[0] - card[0]) * k))
            y = card[1] + int(round((spot[1] - card[1]) * k))
            if 0.15 < t < 0.85:
                ghost = cardart.card(s.card, CN.convertToPixels(8), False)
                g.setAlpha(150)
                g.drawImage(ghost, x - on.getAbsoluteX() + on.getX() - ghost.getWidth() // 2,
                            y - on.getAbsoluteY() + on.getY() - ghost.getHeight() // 2)
                g.setAlpha(255)
            self._hand(g, x, y, t < 0.2 or t > 0.8)
            return
        at = card if card is not None else spot
        if at is None:
            return
        self._ring(g, at[0], at[1], now, 0x7be07b if s.card is not None else 0xffd34d)
        bob = int(round(math.sin(now / 180.0) * CN.convertToPixels(1.5)))
        self._hand(g, at[0], at[1] + bob, False)

    def _hand(self, g, x, y, pressing):
        """The finger with its tip on (x, y), in absolute coordinates."""
        on = self._on
        f = self._finger
        fx = x - on.getAbsoluteX() + on.getX() - f.getWidth() * 2 // 5
        fy = y - on.getAbsoluteY() + on.getY() - f.getHeight() // 10 + (CN.convertToPixels(0.6) if pressing else 0)
        g.setAlpha(90)
        g.drawImage(self._shadow, fx + 3, fy + 4)
        g.setAlpha(255)
        g.drawImage(f, fx, fy)

    def _ring(self, g, x, y, now, color):
        on = self._on
        base = CN.convertToPixels(6)
        p = (now % 1200) / 1200.0
        r = base + int(round(base * 0.6 * p))
        g.setColor(color)
        g.setAlpha(int(round(220 * (1.0 - p))))
        cx = x - on.getAbsoluteX() + on.getX()
        cy = y - on.getAbsoluteY() + on.getY()
        for w in range(3):
            g.drawArc(cx - r + w, cy - r + w, (r - w) * 2, (r - w) * 2, 0, 360)
        g.setAlpha(60)
        g.fillArc(cx - base // 2, cy - base // 2, base, base, 0, 360)
        g.setAlpha(255)

    def _spot(self, s):
        battle = self._tutorial._battle
        if s.targetX == ELIXIR:
            return self._center(battle.elixirBar())
        if s.targetX == NONE:
            return None
        return battle.view().screenPoint(s.targetX, s.targetY)

    def _center(self, c):
        if c is None or c.getWidth() <= 0:
            return None
        return [c.getAbsoluteX() + c.getWidth() // 2, c.getAbsoluteY() + c.getHeight() // 2]
