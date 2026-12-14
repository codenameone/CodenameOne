"""The shape of a city route, scaled into a unit square, and the minimap
that draws it with the runner's progress along it."""
import math

from java.com.codename1.ui import CN, Component, Stroke
from java.com.codename1.ui.geom import Dimension, GeneralPath


class CityPath:
    def __init__(self, x, y, along):
        self.x = x
        self.y = y
        self.along = along

    @staticmethod
    def of(points):
        n = len(points)
        if n < 2:
            return None
        lat0 = sum(p.getLatitude() for p in points)
        k = math.cos(math.radians(lat0 / n))
        px = [p.getLongitude() * k for p in points]
        py = [-p.getLatitude() for p in points]
        minX, maxX, minY, maxY = min(px), max(px), min(py), max(py)
        span = max(1e-9, max(maxX - minX, maxY - minY))
        offX = (span - (maxX - minX)) / 2
        offY = (span - (maxY - minY)) / 2
        x = [(v - minX + offX) / span for v in px]
        y = [(v - minY + offY) / span for v in py]
        along = [0.0] * n
        for i in range(1, n):
            dx = x[i] - x[i - 1]
            dy = y[i] - y[i - 1]
            along[i] = along[i - 1] + math.sqrt(dx * dx + dy * dy)
        return CityPath(x, y, along)


class Minimap(Component):
    def __init__(self, path):
        super().__init__()
        self._path = path
        self._progress = 0.0
        self.setUIID("CityMinimap")
        self.setFocusable(False)

    def setProgress(self, p):
        clamped = max(0.0, min(1.0, p))
        if abs(clamped - self._progress) > 0.002:
            self._progress = clamped
            self.repaint()

    def calcPreferredSize(self):
        s = CN.convertToPixels(17)
        return Dimension(s, s)

    def paint(self, g):
        super().paint(g)
        path = self._path
        pad = CN.convertToPixels(1.8)
        ox = self.getX() + pad
        oy = self.getY() + pad
        size = min(self.getWidth(), self.getHeight()) - pad * 2
        if size <= 0:
            return
        g.setAntiAliased(True)
        lit = path.along[-1] * self._progress
        everything = GeneralPath()
        done = GeneralPath()
        hx = path.x[0]
        hy = path.y[0]
        everything.moveTo(ox + path.x[0] * size, oy + path.y[0] * size)
        done.moveTo(ox + path.x[0] * size, oy + path.y[0] * size)
        for i in range(1, len(path.x)):
            everything.lineTo(ox + path.x[i] * size, oy + path.y[i] * size)
            if path.along[i] <= lit:
                done.lineTo(ox + path.x[i] * size, oy + path.y[i] * size)
                hx = path.x[i]
                hy = path.y[i]
            elif path.along[i - 1] < lit:
                t = (lit - path.along[i - 1]) / (path.along[i] - path.along[i - 1])
                hx = path.x[i - 1] + (path.x[i] - path.x[i - 1]) * t
                hy = path.y[i - 1] + (path.y[i] - path.y[i - 1]) * t
                done.lineTo(ox + hx * size, oy + hy * size)
        w = max(2, CN.convertToPixels(0.6))
        alpha = g.getAlpha()
        g.setColor(0x6b7bd6)
        g.setAlpha(170)
        g.drawShape(everything, Stroke(w, Stroke.CAP_ROUND, Stroke.JOIN_ROUND, 1.0))
        g.setAlpha(255)
        g.setColor(0xd4ff3a)
        g.drawShape(done, Stroke(w + 1, Stroke.CAP_ROUND, Stroke.JOIN_ROUND, 1.0))
        fx = int(ox + path.x[-1] * size)
        fy = int(oy + path.y[-1] * size)
        g.setColor(0xff4f9a)
        g.fillArc(fx - w * 2, fy - w * 2, w * 4, w * 4, 0, 360)
        g.setColor(0xffffff)
        g.fillArc(int(ox + hx * size) - w * 2, int(oy + hy * size) - w * 2, w * 4, w * 4, 0, 360)
        g.setAlpha(alpha)
