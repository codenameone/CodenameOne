"""The attract-mode walkthrough: the app driving itself through sign-in, the
home screen's rewards, the deck, the trophy room, the training battle and a
practice battle with its finishing camera sweep. It is what the sample's
promotional video is recorded from, so a recording needs nobody's hands --
open ``skirmish://tour?server=http://host:port`` and start the screen
recorder.

It drives the real screens the way a finger would: presses and releases at a
component's position, so every listener, transition and animation is the one
a player sees, and a ripple marks each touch for the viewer."""
import time

from java.com.codename1.io import Log
from java.com.codename1.ui import CN, Component, Container, Display, Form, TextArea
from java.com.codename1.ui import Painter
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.skirmish.rules import Arena, CardDef, Cards, Deck
from java.java.lang import Thread

from skirmish.net import session
from skirmish.ui import resultform, tutorial
from skirmish.battle.battleview import BattleView

EMAIL = "player@skirmish.example"
PASSWORD = "skirmish-demo"


def start():
    """Starts the walkthrough on its own thread; it waits on the EDT the way
    a person would, so the EDT stays free to animate."""
    t = Thread(_run)
    t.setName("tour")
    t.start()


def _run():
    try:
        _script()
    except Exception as err:
        Log.p("[tour] " + str(err))


def _script():
    # Sign in, typed out.
    _waitForForm("signin")
    _pause(1500)
    _typeInto("email", EMAIL)
    _typeInto("password", PASSWORD)
    _pause(400)
    _tap("signInButton")
    _until(lambda: session.user() is not None, 30000)
    _waitForForm("home")
    _pause(2500)
    # The rewards: a quest to claim and a chest to open.
    claim = _search("claim-", True)
    if claim is not None:
        _scrollTo(claim)
        _pause(900)
        _tapComponent(claim)
        _collect()
    if _has("chest0"):
        _scrollTo(_find("chest0"))
        _pause(900)
        _tap("chest0")
        _collect()
    _scrollTo(_find("deckStrip"))
    _pause(1800)
    # The collection and the trophy room.
    _visit("deckButton", "deck", 3500)
    _visit("achievementsButton", "achievements", 3500)
    # The training battle, followed the way a new player follows it.
    _scrollTo(_find("tutorialButton"))
    _pause(600)
    _tap("tutorialButton")
    _waitForForm("battle")
    _tutorial(_arena())
    _waitForForm("home")
    _pause(1500)
    # A practice battle against the bot, ending on the camera sweep.
    _scrollTo(_find("practiceButton"))
    _pause(500)
    _tap("practiceButton")
    _waitForForm("battle")
    _battle(_arena())


# ------------------------------------------------------------- scenes

def _tutorial(view):
    """Follows the lesson step by step, doing whatever the mentor asks
    for."""
    last = ""
    lastAt = 0
    deadline = _now() + 240000
    while _now() < deadline:
        state = tutorial.tourState()
        if state == "free":
            break
        if state == "next" and _has("coachNext"):
            # Long enough to read the bubble.
            _pause(2800)
            _tap("coachNext")
            _pause(800)
        elif state.startswith("choose:") and _fresh(state, last, lastAt):
            lastAt = _now()
            _pause(1500)
            slot = _slot(view, state[7:])
            if slot >= 0:
                _tap("card%d" % slot)
            _pause(900)
        elif state.startswith("place:") and _fresh(state, last, lastAt):
            lastAt = _now()
            _pause(1500)
            parts = state.split(":")
            _place(view, int(parts[2]), int(parts[3]))
            _pause(900)
        else:
            _pause(200)
        last = state
    # A short free fight, then the lesson's reward.
    _play(view, 14000)
    _onEdt(lambda: view.previewFinale(0))
    _pause(3800)

    def finish():
        view.stop()
        tutorial.finishForTour()

    _onEdt(finish)
    _collect()


def _fresh(state, last, lastAt):
    """A step is acted on once, and again only if it has not moved on after
    a few seconds -- a touch that landed during a transition."""
    return state != last or _now() - lastAt > 5000


def _battle(view):
    _play(view, 30000)
    _onEdt(lambda: view.previewFinale(0))
    _pause(4200)
    m = view.driver().match()

    def done():
        view.stop()
        resultform.show(resultform.Outcome("practice", 1, max(1, m.player(0).crowns()), m.player(1).crowns(),
                                           0, 0, None, None, "You", "Training Bot", 0))

    _onEdt(done)
    _waitForForm("result")
    _pause(3500)
    Log.p("[tour] done")


def _play(view, millis):
    """Plays the hand for ``millis``: whenever a card is affordable, it goes
    down by the bridge of the lane the enemy is weaker in."""
    end = _now() + millis
    lane = 0
    while _now() < end:
        m = view.driver().match()
        if m.isOver():
            return
        slot = _affordable(view)
        if slot >= 0 and _has("card%d" % slot):
            card = Cards.get(m.player(view.driver().me()).hand(slot))
            _tap("card%d" % slot)
            _pause(700)
            x = Arena.CLASSIC.laneX(0) if lane % 2 == 0 else Arena.CLASSIC.laneX(1)
            if card.kind == CardDef.SPELL:
                y = Arena.CLASSIC.mirrorY(Arena.CLASSIC.princessY())
            else:
                y = 19 * Arena.TILE
            _place(view, x, y)
            lane += 1
            _pause(2200)
        else:
            _pause(300)


def _affordable(view):
    m = view.driver().match()
    me = view.driver().me()
    for i in range(Deck.HAND):
        cid = m.player(me).hand(i)
        if cid is not None and Cards.get(cid).cost <= m.player(me).wholeElixir():
            return i
    return -1


def _slot(view, card):
    for i in range(Deck.HAND):
        if card == view.driver().match().player(0).hand(i):
            return i
    return -1


def _place(view, ax, ay):
    _until(lambda: view.screenPoint(ax, ay) is not None, 5000)
    p = view.screenPoint(ax, ay)
    _touch(p[0], p[1])


def _arena():
    _until(lambda: isinstance(_find("arena"), BattleView), 20000)
    return _find("arena")


def _visit(button, form, stay):
    _scrollTo(_find(button))
    _pause(600)
    _tap(button)
    _waitForForm(form)
    _pause(stay)

    def showRipple():
        f = Display.getInstance().getCurrent()
        b = f.getToolbar().findCommandComponent(f.getBackCommand())
        if b is not None:
            _ripple(f, b.getAbsoluteX() + b.getWidth() // 2, b.getAbsoluteY() + b.getHeight() // 2)

    _onEdt(showRipple)
    _pause(250)
    _onEdt(lambda: Display.getInstance().getCurrent().getBackCommand().actionPerformed(None))
    _waitForForm("home")
    _pause(1200)


def _collect():
    _until(lambda: _has("collectReward"), 15000)
    _pause(3200)
    _tap("collectReward")
    _pause(1500)


# ------------------------------------------------------------- fingers

def _typeInto(name, text):
    _until(lambda: isinstance(_find(name), TextArea), 20000)
    field = _find(name)
    _onEdt(lambda: _ripple(Display.getInstance().getCurrent(),
                           field.getAbsoluteX() + field.getWidth() // 2,
                           field.getAbsoluteY() + field.getHeight() // 2))
    _pause(300)
    for i in range(1, len(text) + 1):
        _onEdt(lambda part=text[:i]: field.setText(part))
        _pause(70)


def _tap(name):
    _until(lambda: _find(name) is not None, 20000)
    _tapComponent(_find(name))


def _tapComponent(c):
    _touch(c.getAbsoluteX() + c.getWidth() // 2, c.getAbsoluteY() + c.getHeight() // 2)


def _touch(x, y):
    """A press and a release at a point, with the ripple drawn where it
    lands."""
    def press():
        f = Display.getInstance().getCurrent()
        _ripple(f, x, y)
        f.pointerPressed(x, y)

    _onEdt(press)
    _pause(120)
    _onEdt(lambda: Display.getInstance().getCurrent().pointerReleased(x, y))


def _scrollTo(c):
    if c is None:
        return

    def scroll():
        scroller = c.getParent()
        while scroller is not None and not scroller.isScrollableY():
            scroller = scroller.getParent()
        if scroller is not None:
            scroller.scrollComponentToVisible(c)

    _onEdt(scroll)
    _pause(700)


class _Ripple(Painter):
    """A ring that grows and fades where a touch landed, painted over the
    form so it shows on any screen."""

    def __init__(self, x, y):
        super().__init__()
        self._x = x
        self._y = y
        self._start = _now()
        self._max = CN.convertToPixels(9)

    def paint(self, g, rect):
        age = _now() - self._start
        if age > 600:
            return
        r = int(self._max * (0.35 + 0.65 * age / 600.0))
        alpha = g.getAlpha()
        g.setAntiAliased(True)
        g.setColor(0xffffff)
        g.setAlpha(int(170 * (1.0 - age / 600.0)))
        g.fillArc(self._x - r, self._y - r, r * 2, r * 2, 0, 360)
        g.setAlpha(int(255 * (1.0 - age / 600.0)))
        g.setColor(0xffd34d)
        g.drawArc(self._x - r, self._y - r, r * 2, r * 2, 0, 360)
        g.setAlpha(alpha)


def _ripple(f, x, y):
    if f is None:
        return
    f.setGlassPane(_Ripple(x, y))
    for i in range(1, 9):
        UITimer.timer(i * 80, False, f, f.repaint)


# ------------------------------------------------------------- waiting

def _now():
    return int(time.time() * 1000)


def _until(check, timeout):
    deadline = _now() + timeout
    while not check():
        if _now() > deadline:
            raise RuntimeError("The tour gave up waiting")
        _pause(100)


def _waitForForm(name):
    def there():
        current = Display.getInstance().getCurrent()
        return current is not None and name == current.getName()

    _until(there, 40000)
    _pause(300)


def _pause(millis):
    Thread.sleep(millis)


def _onEdt(fn):
    CN.callSeriallyAndWait(fn)


def _has(name):
    return _find(name) is not None


def _find(name):
    return _search(name, False)


def _search(name, prefix):
    """The form's own children are its content pane's, so the title area and
    the layered pane (where the mentor's bubble lives) are searched too."""
    f = Display.getInstance().getCurrent()
    if f is None:
        return None
    for root in (f.getContentPane(), f.getTitleArea(), f.getLayeredPane()):
        found = None if root is None else _within(root, name, prefix)
        if found is not None:
            return found
    return None


def _within(c, name, prefix):
    for i in range(c.getComponentCount()):
        k = c.getComponentAt(i)
        n = k.getName()
        if n is not None and (n.startswith(name) if prefix else n == name):
            return k
        if isinstance(k, Container):
            found = _within(k, name, prefix)
            if found is not None:
                return found
    return None
