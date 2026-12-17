"""A recorded run played back on the track: pause, speed, a scrub bar, and
following any runner of a race."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Form, Label, Slider
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.dash.rules import Replay, Run

from dash.net import api, session
from dash.run import levels
from dash.run.driver import ReplayDriver
from dash.ui import ui


def load(id):
    api.game().replay(id, Net.to(lambda r: ui.later(lambda: open(r, None)), ui.failed))


def _names(r):
    return None if r.names() is None else [str(n) for n in r.names()]


def open(r, back):
    replay = Replay.decode(r.replay())
    level = levels.resolve(replay.levelId())
    if level is not None:
        show(level, replay, _names(r), back)
        return
    pack = levels.packOf(replay.levelId())
    if pack is None:
        ui.toast("This replay's level is not in this version of the game.")
        return

    def got(p):
        def go():
            levels.remember(p.content())
            found = levels.resolve(replay.levelId())
            if found is None:
                ui.toast("The level was changed after this run, so it cannot be replayed.")
            else:
                show(found, replay, _names(r), back)
        ui.later(go)

    api.forge().pack(pack, Net.to(got, ui.failed))


def show(level, replay, names, back):
    me = 0
    if names is not None and session.user() is not None:
        for i, n in enumerate(names):
            if session.user().displayName() == n:
                me = i
    _ReplayScreen(ReplayDriver(level, replay, names, me), back).build()


class _ReplayScreen:
    def __init__(self, driver, back):
        self._driver = driver
        self._back = back
        self._scrub = Slider()
        self._clock = Label("0:00", "RunClock")
        self._dragging = False

    def build(self):
        from dash.run.runview import RunView
        driver = self._driver
        view = RunView(driver)
        view.setName("track")
        view.setHud(self)
        f = Form(driver.run.level().name, BorderLayout())
        f.setName("replay")
        f.setUIID("RunScreen")

        def leave():
            from dash.ui import historyform, signinform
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
        if driver.run.runnerCount() > 1:
            follow = ui.button(driver.name(driver.me), "ReplayButton", "follow", None)

            def nextRunner(e):
                driver.follow((driver.me + 1) % driver.run.runnerCount())
                follow.setText(driver.name(driver.me))

            follow.addActionListener(nextRunner)
            controls.add(BorderLayout.NORTH, follow)
        f.add(BorderLayout.SOUTH, controls)
        f.show()
        view.start()

    def _drag(self, on):
        self._dragging = on

    def ticked(self, r):
        if not self._dragging:
            self._scrub.setProgress(r.tick())
        s = r.tick() // Run.TICKS_PER_SECOND
        self._clock.setText(str(s // 60) + ":" + ("0" if s % 60 < 10 else "") + str(s % 60))

    def ended(self, r):
        self._driver.setPaused(True)
