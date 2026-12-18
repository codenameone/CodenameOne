"""The page the game is played on, as a grid of springs.

Every crossing of the ruled lines is a point mass tied to where it was
printed. A burst pushes the points out and an inkwell pulls them in, and
the springs bring them back, so the lines ripple and pucker the way a sheet
of paper would if you could poke it. ``ArenaView`` draws the horizontal
lines blue and one column red, which is all it takes to read as a page of
a school notebook.

The grid is plain arithmetic with no UI in it."""
import math

_STIFFNESS = 38.0
_DAMPING = 5.5
# Neighbours pull toward each other too, which is what makes a poke
# spread out as a ripple instead of staying a dent.
_COUPLING = 16.0
_MAX_OFFSET = 70.0


class Sheet:
    def __init__(self, width, height, spacing):
        self.spacing = spacing
        self.cols = int(width / spacing) + 1
        self.rows = int(height / spacing) + 1
        n = self.cols * self.rows
        # Displacement from the printed position, per point, row major.
        self.dx = [0.0] * n
        self.dy = [0.0] * n
        self._vx = [0.0] * n
        self._vy = [0.0] * n

    def poke(self, x, y, radius, strength):
        """Pushes every point within ``radius`` of (x, y) away from it, or
        toward it when ``strength`` is negative. The push fades linearly to
        the edge."""
        spacing = self.spacing
        cols = self.cols
        c0 = max(0, int((x - radius) / spacing))
        c1 = min(cols - 1, int((x + radius) / spacing) + 1)
        r0 = max(0, int((y - radius) / spacing))
        r1 = min(self.rows - 1, int((y + radius) / spacing) + 1)
        r2 = radius * radius
        dx = self.dx
        dy = self.dy
        vx = self._vx
        vy = self._vy
        for r in range(r0, r1 + 1):
            for c in range(c0, c1 + 1):
                i = r * cols + c
                px = c * spacing + dx[i] - x
                py = r * spacing + dy[i] - y
                d2 = px * px + py * py
                if d2 >= r2 or d2 < 0.0001:
                    continue
                d = math.sqrt(d2)
                f = strength * (1 - d / radius)
                vx[i] += px / d * f
                vy[i] += py / d * f

    def update(self, dt):
        cols = self.cols
        n = cols * self.rows
        dx = self.dx
        dy = self.dy
        vx = self._vx
        vy = self._vy
        for i in range(n):
            c = i % cols
            ax = -_STIFFNESS * dx[i] - _DAMPING * vx[i]
            ay = -_STIFFNESS * dy[i] - _DAMPING * vy[i]
            sx = 0.0
            sy = 0.0
            k = 0
            if c > 0:
                sx += dx[i - 1]
                sy += dy[i - 1]
                k += 1
            if c < cols - 1:
                sx += dx[i + 1]
                sy += dy[i + 1]
                k += 1
            if i >= cols:
                sx += dx[i - cols]
                sy += dy[i - cols]
                k += 1
            if i + cols < n:
                sx += dx[i + cols]
                sy += dy[i + cols]
                k += 1
            if k > 0:
                ax += _COUPLING * (sx / k - dx[i])
                ay += _COUPLING * (sy / k - dy[i])
            vx[i] += ax * dt
            vy[i] += ay * dt
        for i in range(n):
            dx[i] = _clamp(dx[i] + vx[i] * dt)
            dy[i] = _clamp(dy[i] + vy[i] * dt)

    def x(self, col, row):
        """The point's position on the sheet now."""
        return col * self.spacing + self.dx[row * self.cols + col]

    def y(self, col, row):
        return row * self.spacing + self.dy[row * self.cols + col]

    def reset(self):
        for i in range(len(self.dx)):
            self.dx[i] = 0.0
            self.dy[i] = 0.0
            self._vx[i] = 0.0
            self._vy[i] = 0.0


def _clamp(v):
    return _MAX_OFFSET if v > _MAX_OFFSET else -_MAX_OFFSET if v < -_MAX_OFFSET else v
