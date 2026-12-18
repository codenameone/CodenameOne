"""A character turning slowly on the spot, playing one of its clips: how the
card editor shows a model before it goes into a battle."""
from java.com.codename1.gaming import AnimatedModel, GameView
from java.com.codename1.io import Log
from java.com.codename1.ui import CN
from java.com.codename1.ui.geom import Dimension

from skirmish.battle import actor, models
from skirmish.util import i32


class ModelPreview(GameView):
    def __init__(self, model, tint, clip):
        """``model`` is a bundled name or ``asset:<sha256>`` of a downloaded
        file."""
        super().__init__()
        self._model = model
        self._tint = tint
        self._clip = clip
        self._shown = None
        self._yaw = 0.0
        self.setClearColor(i32(0xff2b3440))

    def play(self, name):
        """Plays ``name`` from now on."""
        self._clip = name
        if self._shown is not None and name is not None:
            self._shown.play(name, True)

    def calcPreferredSize(self):
        s = min(CN.convertToPixels(55), CN.getDisplayWidth() - CN.convertToPixels(8))
        return Dimension(s, s * 3 // 4)

    def onSetup(self, d):
        self.getLight().setDirection(-0.35, -1.0, -0.6).setColor(i32(0xfffff4e0)).setAmbientColor(i32(0xff8a8f9a))
        cam = self.getCamera()
        cam.setPerspective(35.0, 1.0, 50.0)
        cam.setPosition(0.0, 1.6, 5.2)
        cam.setTarget(0.0, 0.9, 0.0)
        try:
            self._shown = AnimatedModel(d, models.scene(self._model))
        except RuntimeError as e:
            Log.e(e)
            return
        shown = self._shown
        b = actor.bounds(shown)
        h = max(0.01, b[4] - b[1])
        s = 2.0 / h
        shown.setScale(s)
        shown.setPosition(0.0, -b[1] * s, 0.0)
        if self._tint != models.WHITE:
            shown.setTint(self._tint)
        if self._clip is not None:
            shown.play(self._clip, True)
        shown.addTo(self)

    def update(self, dt):
        if self._shown is None:
            return
        self._yaw += dt * 30.0
        self._shown.setRotation(0.0, self._yaw, 0.0)
        self._shown.update(dt)
