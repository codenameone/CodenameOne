# A float region assigns locals at the top of a loop body; a second region
# inside a later `if` in the same body assigns them again. Each region's
# doubles live in a block of their own, or the Java would declare them twice.

_STIFFNESS = 40.0
_DAMPING = 6.0
_COUPLING = 9.0


class Springs:
    def __init__(self, n):
        self.dx = [0.5 - 0.25 * i for i in range(n)]
        self.dy = [0.1 * i for i in range(n)]
        self._vx = [0.0] * n
        self._vy = [0.0] * n

    def update(self, dt):
        dx = self.dx
        dy = self.dy
        vx = self._vx
        vy = self._vy
        n = len(dx)
        for i in range(n):
            ax = -_STIFFNESS * dx[i] - _DAMPING * vx[i]
            ay = -_STIFFNESS * dy[i] - _DAMPING * vy[i]
            sx = 0.0
            sy = 0.0
            k = 0
            if i > 0:
                sx += dx[i - 1]
                sy += dy[i - 1]
                k += 1
            if k > 0:
                ax += _COUPLING * (sx / k - dx[i])
                ay += _COUPLING * (sy / k - dy[i])
            vx[i] += ax * dt
            vy[i] += ay * dt


s = Springs(4)
for _ in range(3):
    s.update(0.016)
print([round(v, 9) for v in s._vx])
print([round(v, 9) for v in s._vy])
