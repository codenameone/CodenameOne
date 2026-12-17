"""A run on screen: the track with the HUD over it (distance, score, coins,
place, power, the coach's lines and, in a race, chat and emotes), then the
result card once the run is over."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Container, Dialog, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codenameone.examples.dash.api import LevelResultDto
from java.com.codenameone.examples.dash.rules import Content, Input, Replay, Run, Track

from dash.engage import ads, friends, telemetry
from dash.net import api, session
from dash.run import levels
from dash.run.citypath import Minimap
from dash.run.driver import RaceDriver, SoloDriver
from dash.run.runview import RunView
from dash.ui import historyform, kit, nav, rewards, ui

_playtest = None


def playtest(level, back):
    global _playtest
    _playtest = level
    solo(level, level.level.contentHash(), "playtest", None, back)


def solo(level, seed, mode, ghost, back):
    d = SoloDriver(level, seed)
    if ghost is not None and ghost.replay():
        d.ghost(level, Replay.decode(ghost.replay()), ghost.displayName())
    telemetry.runStarted(mode, level.ref)
    runner = None if session.user() is None else session.user().runner()
    _RunScreen(d, mode, [runner], back).start()


def tutorial():
    from dash.ui import levelsform
    solo(levels.official(Content.TUTORIAL), 1, "tutorial", None, levelsform.show)


def daily():
    def got(d):
        def go():
            level = levels.official(d.level())
            if level is None:
                ui.toast("Today's level is not in this version of the game.")
                return
            solo(level, int(d.seed()), "daily", None, nav.home)
        ui.later(go)

    api.game().daily(Net.to(got, ui.failed))


def race(driver, runnerIds, back):
    telemetry.runStarted("race", driver.run.level().id)
    f = _RunScreen(driver, "race", runnerIds, back)
    driver.setListener(_RaceListener(f))
    f.start()


def placeOf(run, i):
    r = run.runner(i)
    p = 0
    for k in range(run.runnerCount()):
        o = run.runner(k)
        if k != i and (o.z > r.z or (o.z == r.z and k < i)):
            p += 1
    return p


def emoteText(id):
    return {"gg": "GG", "wow": "Wow!", "oops": "Oops"}.get(id, "Hi!")


def _hint(bits):
    if bits & Input.JUMP:
        return "  (Up, W or Space)"
    if bits & Input.SLIDE:
        return "  (Down or S)"
    if bits & (Input.LEFT | Input.RIGHT):
        return "  (Left/Right or A/D)"
    return ""


def _headline(stars):
    return {3: "PERFECT RUN", 2: "GREAT RUN", 1: "NICE RUN"}.get(stars, "RUN OVER")


class _RaceListener:
    """What the race driver tells the screen: emotes, chat, the result and a
    lost connection."""

    def __init__(self, screen):
        self._screen = screen

    def emote(self, frm, id):
        self._screen.chat(frm, emoteText(id))

    def chat(self, frm, text):
        self._screen.chat(frm, text)

    def ended(self, places, scores, trophies, coinsWon, raceId):
        self._screen.raceEnded(places, scores, trophies, coinsWon, raceId)

    def lost(self):
        ui.toast("The connection to the race was lost.")
        self._screen.close()


class _RunScreen:
    def __init__(self, driver, mode, runnerIds, back):
        self._driver = driver
        self._mode = mode
        self._back = back
        self._minimap = None
        self._distance = Label("0 m", "HudDistance")
        self._score = Label("0", "HudScore")
        self._coins = Label("0", "HudCoins")
        self._place = Label("", "HudPlace")
        self._countdown = Label("", "HudCountdown")
        self._power = Label("", "HudPower")
        self._street = Label("", "HudStreet")
        self._coach = SpanLabel("")
        self._chatLog = Container(BoxLayout.y())
        self._nextLine = 0
        view = RunView(driver)
        self._view = view
        view.setName("track")
        view.setRunnerIds(runnerIds)
        view.setHud(self)
        level = driver.run.level()
        form = Form(level.name, BorderLayout())
        self._form = form
        form.setName("run")
        form.setUIID("RunScreen")
        form.getToolbar().hideToolbar()

        hud = Container(BorderLayout())
        self._hud = hud
        hud.setSafeArea(True)
        top = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE))
        top.setUIID("HudBar")
        quit = ui.button("", "HudButton", "quit", lambda e: self._quit())
        quit.setMaterialIcon(FontImage.MATERIAL_PAUSE, 4.4)
        left = BoxLayout.encloseY(FlowLayout.encloseIn(quit))
        path = levels.cityPath(level.id)
        if path is not None:
            self._minimap = Minimap(path)
            self._minimap.setName("minimap")
            left.add(self._minimap)
        top.add(BorderLayout.WEST, left)
        mid = Container(BoxLayout.y())
        mid.add(self._distance)
        mid.add(FlowLayout.encloseCenter(self._score))
        self._cityRoute = levels.cityRoute(level.id)
        if self._cityRoute is not None:
            self._street.setName("street")
            ui.glyph(self._street, FontImage.MATERIAL_SIGNPOST, 2.8)
            mid.add(FlowLayout.encloseCenter(self._street))
        top.add(BorderLayout.CENTER, mid)
        ui.glyph(self._coins, FontImage.MATERIAL_MONETIZATION_ON, 3.6)
        ui.glyph(self._power, FontImage.MATERIAL_BOLT, 3.2)
        right = Container(BoxLayout.y())
        right.add(FlowLayout.encloseRight(self._coins))
        right.add(FlowLayout.encloseRight(self._place))
        right.add(FlowLayout.encloseRight(self._power))
        top.add(BorderLayout.EAST, right)
        self._distance.setName("distance")
        self._score.setName("score")
        self._place.setName("place")
        hud.add(BorderLayout.NORTH, top)
        self._coach.setUIID("CoachBubble")
        self._coach.setTextUIID("CoachText")
        self._coach.setName("coach")
        self._coach.setVisible(False)
        self._countdown.setName("countdown")
        middle = Container(BoxLayout.y())
        middle.add(FlowLayout.encloseCenter(self._countdown))
        middle.add(self._coach)
        hud.add(BorderLayout.CENTER, middle)
        if isinstance(driver, RaceDriver):
            bottom = Container(BorderLayout())
            self._chatLog.setUIID("ChatLog")
            bottom.add(BorderLayout.CENTER, self._chatLog)
            emotes = Container(GridLayout(1, 4))
            emotes.setUIID("EmoteBar")
            emotes.setSafeArea(True)
            for id in ("wave", "gg", "wow", "oops"):
                emotes.add(ui.button(emoteText(id), "EmoteButton", "emote-" + id, self._emoter(id)))
            bottom.add(BorderLayout.SOUTH, emotes)
            hud.add(BorderLayout.SOUTH, bottom)
        self._layers = Container(LayeredLayout())
        self._layers.add(view)
        self._layers.add(hud)
        form.add(BorderLayout.CENTER, self._layers)

    def _emoter(self, id):
        return lambda e: self._driver.emote(id)

    def start(self):
        self._form.show()
        self._view.start()

    def _quit(self):
        if isinstance(self._driver, RaceDriver):
            if not Dialog.show("Leave the race?", "You will be placed last.", "Leave", "Stay"):
                return
            self._driver.leave()
        self.close()

    def close(self):
        self._view.stop()
        self._driver.dispose()
        if self._back is not None:
            self._back()
        else:
            nav.home()

    def ticked(self, run):
        driver = self._driver
        me = run.runner(driver.me)
        metres = me.z // Track.UNIT
        self._distance.setText(str(metres) + " m")
        if self._minimap is not None and run.level().length > 0:
            self._minimap.setProgress(me.z / Track.UNIT / run.level().length)
        self._score.setText(str(me.score()))
        if self._cityRoute is not None:
            on = self._cityRoute.streetAt(metres)
            if on != self._street.getText():
                self._street.setText(on)
                self._street.setVisible(len(on) > 0)
                self._form.revalidateLater()
        self._coins.setText(str(me.coins))
        self._power.setText("Shield" if me.shield > 0 else "Magnet" if me.magnet > 0
                            else "Boost" if me.boost > 0 else "")
        wait = driver.countdownTicks()
        self._countdown.setText(str(1 + wait // Run.TICKS_PER_SECOND) if wait > 0 else "")
        if run.runnerCount() > 1:
            self._place.setText(historyform.place(placeOf(run, driver.me)) + " / " + str(run.runnerCount()))
        elif len(driver.ghosts()) > 0:
            g = driver.ghosts()[0].runner(0)
            self._place.setText("Ahead" if me.z >= g.z else "Behind")
        self._lines(run, me)
        self._form.revalidateLater()

    def _quiet(self):
        self._nextLine = 1 << 31
        self._coach.setVisible(False)
        self._hud.setVisible(False)
        self._form.revalidateLater()

    def _lines(self, run, me):
        d = run.level().dialog
        while self._nextLine < d.size() and d.get(self._nextLine).at <= me.z:
            l = d.get(self._nextLine)
            self._nextLine += 1
            self._coach.setText(l.speaker + ": " + l.text + _hint(l.hint))
            self._coach.setVisible(True)
            shown = self._nextLine

            def hide(shown=shown):
                if self._nextLine == shown:
                    self._coach.setVisible(False)
                    self._form.revalidateLater()

            CN.setTimeout(4000, hide)

    def ended(self, run):
        driver = self._driver
        me = run.runner(driver.me)
        self._quiet()
        telemetry.runEnded(self._mode, run.level().id, placeOf(run, driver.me), me.z // Track.UNIT, not me.alive)
        if self._mode == "playtest":
            self._result("FINISHED" if me.alive else "CRASHED AT " + str(me.z // Track.UNIT) + " M", me.score(),
                         "Playtests are not submitted", None)
        elif isinstance(driver, SoloDriver):
            self._submit(driver)

    def _submit(self, d):
        me = d.run.runner(0)
        if session.user() is None:
            self._result("RUN OVER", me.score(), None, None)
            return

        def saved(o):
            def show():
                if self._mode == "tutorial":
                    api.progress().tutorialDone(Net.to(lambda r: None, lambda s, m: None))
                title = "NEW BEST!" if o.score() >= o.best() and o.score() > 0 else _headline(o.stars())
                self._result(title, o.score(), None, o)
            ui.later(show)

        def failed(s, m):
            ui.later(lambda: self._result("RUN OVER", me.score(), "Not saved: " + str(m), None))

        replay = d.replay()
        api.forge().result(LevelResultDto(replay.encode(), levels.citySpec(replay.levelId())), Net.to(saved, failed))

    def _result(self, title, score, note, o):
        self._view.stop()
        closer = [None]
        card = Container(BoxLayout.y())
        card.setUIID("ResultCard")
        card.setName("result")
        card.add(Label(title, "ResultTitle"))
        if o is not None:
            card.add(kit.stars(o.stars(), 3, 9.0))
        card.add(kit.countUp("", score, "ResultScore"))
        card.add(Label("POINTS", "ResultCaption"))
        chips = Container(BoxLayout.x())
        if o is not None:
            best = Label("BEST " + str(o.best()), "StatChip")
            ui.glyph(best, FontImage.MATERIAL_EMOJI_EVENTS, 3.0)
            chips.add(best)
            if o.rank() > 0:
                rank = Label("RANK #" + str(o.rank()), "StatChip")
                ui.glyph(rank, FontImage.MATERIAL_LEADERBOARD, 3.0)
                chips.add(rank)
        if note is not None:
            chips.add(Label(note, "ResultCaption"))
        card.add(FlowLayout.encloseCenter(chips))

        def again(e):
            closer[0]()
            self._again()

        againButton = ui.button("RUN AGAIN", "CardGo", "again", again)
        againButton.setMaterialIcon(FontImage.MATERIAL_REPLAY, 4.4)
        card.add(againButton)
        playtesting = self._mode == "playtest"
        buttons = Container(GridLayout(1, 1 if playtesting else 2))
        if not playtesting:
            def scores(e):
                from dash.ui import scoresform
                closer[0]()
                self._driver.dispose()
                scoresform.show(self._driver.run.level().id, None)

            scoresButton = ui.button("Scores", "CardAction", "scores", scores)
            ui.glyph(scoresButton, FontImage.MATERIAL_LEADERBOARD, 3.4)
            buttons.add(scoresButton)

        def home(e):
            closer[0]()
            self.close()

        done = ui.button("Home", "CardAction", "done", home)
        ui.glyph(done, FontImage.MATERIAL_HOME, 3.4)
        buttons.add(done)
        card.add(buttons)

        def after():
            closer[0] = self._overlay(card)
            ads.betweenRuns(ui.adFree())

        if o is not None and o.reward() is not None and (o.reward().coins() > 0 or o.reward().xp() > 0):
            rewards.show(o.reward(), lambda: rewards.afterRun(after, self._overlay), self._overlay)
        else:
            rewards.afterRun(after, self._overlay)

    def _overlay(self, card):
        dim = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER))
        dim.setUIID("RunDim")
        scroll = BoxLayout.encloseY(card)
        scroll.setScrollableY(True)
        scroll.setScrollVisible(False)
        dim.add(BorderLayout.CENTER, scroll)
        self._layers.add(dim)
        self._form.revalidate()

        def close():
            self._layers.removeComponent(dim)
            self._form.revalidate()

        return close

    def _again(self):
        driver = self._driver
        driver.dispose()
        if self._mode == "playtest":
            solo(_playtest, driver.run.seed(), self._mode, None, self._back)
            return
        p = levels.resolve(driver.replay().levelId())
        if p is not None:
            solo(p, driver.run.seed(), self._mode, None, self._back)
        else:
            self.close()

    def chat(self, frm, text):
        self._chatLog.add(Label(frm + ": " + text, "ChatLine"))
        while self._chatLog.getComponentCount() > 3:
            self._chatLog.removeComponent(self._chatLog.getComponentAt(0))
        self._form.revalidateLater()

    def raceEnded(self, places, scores, trophies, coinsWon, raceId):
        from dash.ui import replayform
        driver = self._driver
        self._view.stop()
        self._quiet()
        mine = places[driver.me] if driver.me < len(places) else 0
        friends.raceFinished(mine == 0)
        lines = []
        for p in range(len(places)):
            for i in range(len(places)):
                if places[i] == p:
                    lines.append(historyform.place(p) + "  " + driver.name(i) + "  "
                                 + str(scores[i] if i < len(scores) else 0))
        text = "\n".join(lines) + ("\n" if lines else "") + "\n" + ("+" if trophies >= 0 else "") + str(trophies) \
            + " trophies   +" + str(coinsWon) + " coins"
        closer = [None]
        d = Container(BoxLayout.y())
        d.setUIID("ResultCard")
        d.setName("raceResult")
        d.add(Label(historyform.place(mine) + " place", "ResultTitle"))
        d.add(ui.text(text, "ResultLine"))
        buttons = Container(GridLayout(1, 2))

        def replay(e):
            closer[0]()
            driver.dispose()
            replayform.load(raceId)

        replayButton = ui.button("Replay", "CardAction", "replayRace", replay)
        ui.glyph(replayButton, FontImage.MATERIAL_REPLAY, 3.4)
        buttons.add(replayButton)

        def home(e):
            closer[0]()
            self.close()

        done = ui.button("Home", "CardAction", "done", home)
        ui.glyph(done, FontImage.MATERIAL_HOME, 3.4)
        buttons.add(done)
        d.add(buttons)

        def show():
            closer[0] = self._overlay(d)

        rewards.afterRun(show, self._overlay)

    def view(self):
        return self._view
