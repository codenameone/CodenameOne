"""A run: the ArenaView filling the screen, the Hud over it, a pause
button, and the card that comes up when the last quill is lost."""
from java.com.codename1.ui import Button, CN, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout

from papercut.play import arena as ar
from papercut.play import hud as hudmod
from papercut.play import sfx
from papercut.play.arena import Arena
from papercut.play.arenaview import ArenaView
from papercut.play.hud import Hud


class PlayForm(Form):
    """``outcome`` (told how a run ended, to submit it and move on) is a Python
    callable ``(arena, form)``. The ArenaView host contract (runOver,
    hudChanged) is implemented here by name."""

    def __init__(self, mode, seed, outcome):
        super().__init__(BorderLayout())
        self.setName("play")
        self._mode = mode
        self._seed = seed
        self._outcome = outcome
        self._overlay = None
        self.setUIID("Form")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        self.getToolbar().setUIID("Container")
        view = ArenaView(Arena(mode, seed))
        self._view = view
        view.setHost(self)
        self._hud = Hud(view)
        pause = Button("", "HudButton")
        pause.setName("pause")
        FontImage.setMaterialIcon(pause, FontImage.MATERIAL_PAUSE, 4.0)
        pause.addActionListener(lambda e: self._pause())
        self._layers = Container(LayeredLayout())
        self._layers.add(view).add(self._hud)
        self._layers.add(FlowLayout.encloseRightBottom(pause))
        self.add(BorderLayout.CENTER, self._layers)
        if mode == ar.DAILY:
            self._hud.banner("Today's sheet")
        elif mode == ar.FOLD:
            self._hud.banner("Fly through the gates")
        self.addShowListener(lambda e: view.start())

    def getView(self):
        return self._view

    def hudChanged(self):
        hud = self._hud
        CN.callSerially(lambda: hud.repaint())

    def runOver(self, arena):
        if self._outcome is not None:
            self._outcome(arena, self)
        else:
            self.showOver(arena, None)

    def showOver(self, arena, note):
        """The end-of-run card: the score, a note (a new best, a rank), and the
        way on."""
        from papercut.ui import nav, runs
        mode = self._mode
        card = Container(BoxLayout.y(), "Card")
        card.add(Label("Folded!" if mode == ar.FOLD else "Torn up!", "CardTitle"))
        card.add(Label(hudmod.format(arena.score), "BigScore"))
        line = str(arena.kills) + " cut out  -  " + str(int(arena.time)) + " s"
        if mode == ar.FOLD:
            line = str(arena.gates) + " gates  -  " + str(int(arena.time)) + " s"
        card.add(Label(line, "CardText"))
        if note is not None:
            card.add(Label(note, "Accent"))
        again = Button("Again")
        again.setName("again")
        again.addActionListener(lambda e: runs.play(mode))
        home = Button("Menu", "Secondary")
        home.setName("menuFromResult")
        home.addActionListener(lambda e: nav.home())
        card.add(BoxLayout.encloseX(again, home))
        self._showOverlay(card)

    def _pause(self):
        from papercut.ui import nav
        view = self._view
        if self._overlay is not None or view.getArena().over:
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
        quit = Button("Quit run", "Secondary")
        quit.setName("quitRun")

        def doQuit(e):
            view.stop()
            nav.home()

        quit.addActionListener(doQuit)
        card.add(resume).add(sound).add(quit)
        self._showOverlay(card)

    def _showOverlay(self, card):
        """An in-form overlay rather than a Dialog: a dialog over a GPU view
        paints grey on some ports, and this keeps the page visible behind it."""
        self._hideOverlay()
        self._overlay = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim")
        self._overlay.add(BorderLayout.CENTER, card)
        self._layers.add(self._overlay)
        self._layers.revalidate()

    def _hideOverlay(self):
        if self._overlay is not None:
            self._overlay.remove()
            self._overlay = None
            self._layers.revalidate()

    def onShowCompleted(self):
        super().onShowCompleted()
        sfx.play(sfx.FLIP)
