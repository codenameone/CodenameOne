"""A player that is neither good nor hopeless: it flees what is close, aims at
what is nearest and drifts toward ink drops when nothing is in its way.

It flies the menu's background run. ``skill``, from 0 to 1, is how far
ahead it looks and how sharply it reacts."""
import math

from papercut.play import arena as ar
from papercut.play import enemy as en


def _edge(dist, margin):
    return (margin - dist) / margin * 2 if dist < margin else 0.0


class Bot:
    def __init__(self, skill):
        self._skill = skill
        self._wanderX = 1.0
        self._wanderY = 0.0
        self._wanderT = 0.0
        self._react = 0.0

    def think(self, a, dt):
        """Sets the arena's controls for the next step."""
        # A person does not re-read the page sixty times a second. Between
        # glances the bot holds what it decided, which is most of what makes it
        # lose: a snipper that starts its dash mid-glance is seen too late.
        skill = self._skill
        self._react -= dt
        a.bombPressed = False
        if self._react > 0:
            return
        self._react = 0.14 + 0.36 * (1 - skill)
        fleeX = 0.0
        fleeY = 0.0
        bestD = 3.4e38
        target = None
        fold = a.mode == ar.FOLD
        # Attention wears out over a long run, as a person's does.
        look = (140 + 160 * skill) * max(0.45, 1 - a.time / 900)
        for e in a.enemies:
            if e.dead:
                continue
            dx = a.shipX - e.x
            dy = a.shipY - e.y
            d = math.sqrt(dx * dx + dy * dy) + 0.01
            if e.kind == en.GATE:
                # Fly through the middle of a gate, square on to the strip.
                if fold and d < bestD:
                    bestD = d
                    target = e
                continue
            reach = look + e.r + (140 if e.kind == en.SNIPPER else 0)
            if d < reach:
                w = (reach - d) / reach
                fleeX += dx / d * w * w * 3
                fleeY += dy / d * w * w * 3
            if not fold and e.live() and d < bestD:
                bestD = d
                target = e
        # The walls are as dangerous as anything: being cornered is death.
        m = 160.0
        fleeX += _edge(a.shipX, m) - _edge(ar.WIDTH - a.shipX, m)
        fleeY += _edge(a.shipY, m) - _edge(ar.HEIGHT - a.shipY, m)

        mx = fleeX
        my = fleeY
        if mx * mx + my * my < 0.05:
            near = None
            nd = 400.0 * 400.0
            for p in a.drops:
                dx = p.x - a.shipX
                dy = p.y - a.shipY
                d2 = dx * dx + dy * dy
                if d2 < nd:
                    nd = d2
                    near = p
            if fold and target is not None:
                mx = target.x - a.shipX
                my = target.y - a.shipY
            elif near is not None:
                mx = near.x - a.shipX
                my = near.y - a.shipY
            else:
                self._wanderT -= dt
                if self._wanderT <= 0:
                    self._wanderT = 1.5
                    t = a.rnd() * 6.2832
                    self._wanderX = math.cos(t)
                    self._wanderY = math.sin(t)
                mx = self._wanderX + (ar.WIDTH / 2 - a.shipX) / 900
                my = self._wanderY + (ar.HEIGHT / 2 - a.shipY) / 600
        ln = math.sqrt(mx * mx + my * my) + 0.0001
        a.moveX = mx / ln
        a.moveY = my / ln
        if target is not None and not fold:
            # Lead the target by how long the stroke takes to get there.
            t = bestD / ar.SHOT_SPEED * skill
            a.aimX = target.x + target.vx * t - a.shipX
            a.aimY = target.y + target.vy * t - a.shipY
            a.firing = True
        else:
            a.aimX = a.moveX
            a.aimY = a.moveY
            a.firing = not fold
        # Erase the page when boxed in: three things within reach.
        close = 0
        for e in a.enemies:
            if e.live() and e.kind != en.GATE:
                dx = a.shipX - e.x
                dy = a.shipY - e.y
                if dx * dx + dy * dy < 90 * 90:
                    close += 1
        a.bombPressed = close >= 3 and skill > 0.4
