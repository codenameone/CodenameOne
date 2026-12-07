# Micro: small int fields of objects in a list of None filled by index,
# walked with for-in, updated, compared and negated through abs() in a
# method, with a generator from another module (the shape of a
# bouncing-particles step).
from _harness import measure
from _random import Gen


class Dot:
    def __init__(self, g):
        self.px = g.step() % 400
        self.py = g.step() % 400
        self.vx = g.step() % 200 - 100
        self.vy = g.step() % 200 - 100

    def move(self):
        hit = False
        self.px += self.vx
        self.py += self.vy
        if self.px > 400:
            self.px = 400
            self.vx = -abs(self.vx)
            hit = True
        if self.px < 0:
            self.px = 0
            self.vx = abs(self.vx)
            hit = True
        if self.py > 400:
            self.py = 400
            self.vy = -abs(self.vy)
            hit = True
        if self.py < 0:
            self.py = 0
            self.vy = abs(self.vy)
            hit = True
        return hit


def work(size):
    hits = 0
    for _ in range(size):
        g = Gen(4242)
        count = 100
        dots = [None] * count
        for i in range(count):
            dots[i] = Dot(g)
        for _ in range(50):
            for d in dots:
                if d.move():
                    hits += 1
    return hits


measure("mb_fields", work, 400, 10)
