"""A run: the LedgeView filling the screen, the Hud over it, a pause
button, and the card that comes up when the level is cleared or the
lives run out."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.gaming.platformer import Replay
from java.com.codename1.ui import Button, CN, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codenameone.examples.ledge.levels import LevelPack, Scoring

from ledge.play import sfx
from ledge.play.hud import Hud
from ledge.play.ledgeview import LedgeView
from ledge.ui import ui


class PlayForm(Form):
    """``Outcome`` (told how a run ended, to submit it and move on) is a Python
    callable ``(view, form)``. The LedgeView host contract (hudChanged,
    finished) is implemented here by name."""

    def __init__(self, a, b, c, d):
        """``PlayForm(level, seed, daily, outcome)`` for a pack level, or the
        internal ``PlayForm(view, daily, outcome, title)``."""
        if isinstance(a, int):
            view = LedgeView(a, b)
            daily = c
            outcome = d
            title = ("Daily  " if daily else LevelPack.IDS[a] + "  ") + LevelPack.NAMES[a]
        else:
            view = a
            daily = b
            outcome = c
            title = d
        super().__init__(BorderLayout())
        self._overlay = None
        self._back = None
        self.setName("play")
        self._daily = daily
        self._outcome = outcome
        self.setUIID("PlayForm")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        self.getToolbar().setUIID("Container")
        self._view = view
        view.setName("level")
        view.setHost(self)
        self._hud = Hud(view)
        pause = Button("", "HudButton")
        pause.setName("pause")
        FontImage.setMaterialIcon(pause, FontImage.MATERIAL_PAUSE, ui.iconMm(4.5))
        pause.addActionListener(lambda e: self._pause())
        self._layers = Container(LayeredLayout())
        self._layers.add(view)
        self._layers.add(BorderLayout.north(self._hud))
        self._layers.add(pause)
        self._layers.getLayout().setInsets(pause, "1mm 1mm auto auto")
        self._hud.setRightInset(CN.convertToPixels(12))
        self.add(BorderLayout.CENTER, self._layers)
        self._hud.banner(title)
        self.addShowListener(lambda e: view.start())

    @staticmethod
    def test(view, title, back):
        """A play-test of a level from the editor: no scoring, no submission,
        and every way out goes ``back``."""
        f = PlayForm(view, False, None, title)
        f._back = back
        return f

    def getView(self):
        return self._view

    def hudChanged(self, v):
        self._hud.repaint()

    def finished(self, v):
        if self._outcome is not None:
            self._outcome(v, self)
        else:
            self.showResult(v, -1, None)

    def showResult(self, v, stars, note):
        """The end-of-run card. ``stars`` is the server's verdict when it has
        one, -1 to work it out here (a guest's run, or the server unreachable)."""
        from ledge.ui import nav, runs
        w = v.getWorld()
        index = v.getLevelIndex()
        cleared = w.isComplete()
        if self._back is not None:
            self._showTestResult(w)
            return
        daily = self._daily
        card = Container(BoxLayout.y(), "Card")
        card.setName("result")
        card.add(Label("Cleared!" if cleared else "Out of lives", "CardTitle"))
        if cleared:
            r = Replay.Result(w)
            card.add(self._starRow(stars if stars >= 0 else Scoring.stars(index, r)))
            card.add(Label(Hud.format(Scoring.points(index, r)), "BigScore"))
            line = (Scoring.time(w.getTick()) + "   par " + Scoring.time(LevelPack.PAR[index] * Scoring.TICKS_PER_SECOND)
                    + "   " + str(w.getCoins()) + " coins")
            card.add(Label(line, "CardText"))
            sfx.play("complete")
        else:
            card.add(Label("Reached " + Scoring.time(w.getTick()) + " in", "CardText"))
            sfx.play("gameover")
        if note is not None:
            n = SpanLabel(note, "Accent")
            n.setName("resultNote")
            card.add(n)
        again = Button("Again")
        again.setName("again")
        again.addActionListener(lambda e: runs.play(runs.DAILY if daily else LevelPack.IDS[index]))
        buttons = Container(GridLayout(1, 1))
        buttons.add(again)
        if cleared and not daily and index + 1 < len(LevelPack.IDS):
            nxt = Button("Next")
            nxt.setName("next")
            nxt.addActionListener(lambda e: runs.play(LevelPack.IDS[index + 1]))
            buttons.setLayout(GridLayout(1, 2))
            buttons.add(nxt)
        home = Button("Home" if daily else "World map", "Secondary")
        home.setName("menuFromResult")

        def goHome(e):
            if daily:
                nav.home()
            else:
                from ledge.ui.worldmapform import WorldMapForm
                WorldMapForm.show()

        home.addActionListener(goHome)
        card.add(buttons)
        card.add(home)
        self._showOverlay(card)

    def _showTestResult(self, w):
        card = Container(BoxLayout.y(), "Card")
        card.setName("result")
        card.add(Label("It can be won" if w.isComplete() else "Out of lives", "CardTitle"))
        card.add(Label(Scoring.time(w.getTick()) + "   " + str(w.getCoins()) + " coins", "CardText"))
        sfx.play("complete" if w.isComplete() else "gameover")
        edit = Button("Back to editing")
        edit.setName("backToEditor")
        edit.addActionListener(lambda e: self._back())
        card.add(FlowLayout.encloseCenter(edit))
        self._showOverlay(card)

    @staticmethod
    def _starRow(stars):
        row = Container(FlowLayout(Form.CENTER))
        row.setName("stars")
        for i in range(3):
            l = Label("", "StarOn" if i < stars else "StarOff")
            FontImage.setMaterialIcon(l, FontImage.MATERIAL_STAR, ui.iconMm(9))
            row.add(l)
        return row

    def _pause(self):
        from ledge.ui import nav, runs
        view = self._view
        if self._overlay is not None or view.getWorld().isComplete() or view.getWorld().isGameOver():
            return
        view.pause()
        card = Container(BoxLayout.y(), "Card")
        card.add(Label("Paused", "CardTitle"))
        resume = Button("Resume")
        resume.setName("resume")

        def doResume(e):
            self._hideOverlay()
            view.resume()

        resume.addActionListener(doResume)
        sound = Button("Sound on" if sfx.isMuted() else "Sound off", "Secondary")

        def toggleSound(e):
            sfx.setMuted(not sfx.isMuted())
            sound.setText("Sound on" if sfx.isMuted() else "Sound off")

        sound.addActionListener(toggleSound)
        restart = Button("Restart", "Secondary")

        def doRestart(e):
            view.stop()
            if self._back is not None:
                self._back()
            else:
                runs.play(runs.DAILY if self._daily else LevelPack.IDS[view.getLevelIndex()])

        restart.addActionListener(doRestart)
        quit = Button("Quit", "Secondary")
        quit.setName("quit")

        def doQuit(e):
            view.stop()
            if self._back is not None:
                self._back()
            else:
                nav.home()

        quit.addActionListener(doQuit)
        card.add(resume)
        card.add(restart)
        card.add(sound)
        card.add(quit)
        self._showOverlay(card)

    def _showOverlay(self, card):
        """An in-form overlay rather than a Dialog: a dialog over a GPU view
        paints grey on some ports, and this keeps the level visible behind it."""
        self._hideOverlay()
        self._overlay = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim")
        self._overlay.add(BorderLayout.CENTER, card)
        self._layers.add(self._overlay)
        self._layers.revalidate()
        # A wrapping note only knows its height once it has a width, which
        # the first pass gives it; the second sizes the card around it, or
        # the last button falls off the bottom.
        CN.callSerially(lambda: self._layers.revalidate())

    def _hideOverlay(self):
        if self._overlay is not None:
            self._overlay.remove()
            self._overlay = None
            self._layers.revalidate()

    def onShowCompleted(self):
        super().onShowCompleted()
        CN.callSerially(lambda: self._view.requestFocus())
