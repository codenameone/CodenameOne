"""A replay. Nothing was recorded but the seed, the decks and the cards each
side played: the ``Match`` is simply run again with the same rules, which is
why a replay is a few hundred bytes and why scrubbing is "run from the start
up to here"."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, Container, FontImage, Form, Label, Slider
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.skirmish.rules import Match, Replay

from skirmish.battle.battleview import BattleView
from skirmish.battle.driver import ReplayDriver
from skirmish.net import api, session
from skirmish.ui import ui


def load(matchId):
    def got(r):
        def go():
            me = 1 if session.user() is not None and session.user().username() == r.player1() else 0
            show(Replay.decode(r.replay()), r.name0(), r.name1(), me, None)
        ui.later(go)

    api.game().replay(matchId, Net.to(got, ui.failed))


def show(replay, name0, name1, bottomSeat, back):
    _ReplayScreen(ReplayDriver(replay, name0, name1, bottomSeat), back).build()


class _ReplayScreen:
    def __init__(self, driver, back):
        self._driver = driver
        self._back = back
        self._scrub = Slider()
        self._clock = Label("0:00", "BattleClock")
        self._dragging = False

    def build(self):
        driver = self._driver
        view = BattleView(driver)
        view.setName("arena")
        view.setHud(self)
        f = Form(driver.name(1 - driver.me()) + " vs " + driver.name(driver.me()), BorderLayout())
        f.setName("replay")
        f.setUIID("BattleForm")

        def leave():
            from skirmish.ui import historyform, signinform
            view.stop()
            if self._back is not None:
                self._back()
            elif session.user() is None:
                signinform.show()
            else:
                historyform.show()

        ui.back(f, leave)
        f.add(BorderLayout.CENTER, view)
        scrub = self._scrub
        scrub.setName("scrub")
        scrub.setEditable(True)
        scrub.setMinValue(0)
        scrub.setMaxValue(max(1, driver.length()))
        scrub.addPointerPressedListener(lambda e: self._drag(True))
        scrub.addPointerReleasedListener(lambda e: self._drag(False))

        def changed(kind, index):
            if self._dragging:
                driver.seek(scrub.getProgress())

        scrub.addDataChangedListener(changed)
        pause = ui.button("", "ReplayButton", "pause", None)
        pause.setMaterialIcon(FontImage.MATERIAL_PAUSE)

        def toggle(e):
            driver.setPaused(not driver.isPaused())
            pause.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW if driver.isPaused() else FontImage.MATERIAL_PAUSE)

        pause.addActionListener(toggle)
        speed = ui.button("1x", "ReplayButton", "speed", None)

        def faster(e):
            nxt = 100 if driver.speedPercent() >= 400 else driver.speedPercent() * 2
            driver.setSpeedPercent(nxt)
            speed.setText(str(nxt // 100) + "x")

        speed.addActionListener(faster)
        controls = Container(BorderLayout())
        controls.setUIID("ReplayBar")
        controls.setSafeArea(True)
        controls.add(BorderLayout.WEST, BoxLayout.encloseX(pause, speed))
        controls.add(BorderLayout.CENTER, scrub)
        controls.add(BorderLayout.EAST, self._clock)
        f.add(BorderLayout.SOUTH, controls)
        f.show()
        view.start()

    def _drag(self, down):
        self._dragging = down

    # The BattleView's hud.
    def ticked(self, m):
        if not self._dragging:
            self._scrub.setProgress(m.tick())
        s = m.tick() // Match.TICKS_PER_SECOND
        self._clock.setText("%d:%s%d" % (s // 60, "0" if s % 60 < 10 else "", s % 60))

    def placed(self, card):
        pass

    def ended(self, m):
        self._driver.setPaused(True)
