"""The front camera through the on-device face detector. No frame is kept or
sent anywhere: each one is reduced to a ``FaceSample`` and dropped.

A face feed -- this one, or a script in a test -- answers ``isAvailable()``
(False where there is no camera or no face detector: the trainer then plays
without one and says so), ``preview()`` (a small live preview for the corner
of the table, or None), ``start(listener)`` with a callable taking each
sample, on the EDT, roughly ten a second, and ``stop()``."""
from java.com.codename1.ai.vision import (FaceDetector, FaceLandmarks, VisionCameraView,
                                          VisionPipelineListener)
from java.com.codename1.camera import CameraFacing
from java.com.codename1.io import Log

from tells.trainer import facesample


def reduce(f):
    """A detected face as the few numbers the analyzer reads."""
    box = f.getBounds()
    h = max(0.0001, box.getHeight())
    w = max(0.0001, box.getWidth())
    le = f.getLandmark(FaceLandmarks.LEFT_EYE)
    re = f.getLandmark(FaceLandmarks.RIGHT_EYE)
    ml = f.getLandmark(FaceLandmarks.MOUTH_LEFT)
    mr = f.getLandmark(FaceLandmarks.MOUTH_RIGHT)
    eyes = 0.0
    if le is not None and re is not None:
        eyeY = (le.getY() + re.getY()) / 2
        eyes = (box.getY() + h - eyeY) / h
    smile = f.getSmilingProbability()
    if smile < 0:
        smile = abs(mr.getX() - ml.getX()) / w if ml is not None and mr is not None else 0.0
    return facesample.FaceSample(smile, eyes, f.getYaw(), f.getPitch(), f.getRoll(), True)


class _Faces(VisionPipelineListener):
    def __init__(self, listener):
        self._listener = listener

    def result(self, faces, source):
        if faces is None or len(faces) == 0:
            self._listener(facesample.ABSENT)
        else:
            self._listener(reduce(faces[0]))

    def error(self, err):
        Log.p("Face detection: " + str(err))


class CameraFaceFeed:
    def __init__(self):
        self._view = None
        self._failed = False

    def isAvailable(self):
        if self._failed:
            return False
        try:
            return self._viewOf().isSupported()
        except Exception:
            self._failed = True
            return False

    def _viewOf(self):
        if self._view is None:
            self._view = VisionCameraView(FaceDetector())
            self._view.setFacing(CameraFacing.FRONT)
            self._view.setMaxFps(10)
            self._view.setUIID("FacePreview")
        return self._view

    def preview(self):
        return self._viewOf()

    def start(self, listener):
        v = self._viewOf()
        v.setListener(_Faces(listener))
        try:
            v.start()
        except Exception:
            self._failed = True

    def stop(self):
        if self._view is not None:
            self._view.stop()
