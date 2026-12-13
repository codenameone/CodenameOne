# abs and negation of an int field held as a pair: the long view, and the
# generic path for a big int and for the one long abs overflows; a loop over a
# list of instances read in place, with None in it.
class Ball:
    def __init__(self, v):
        self.x = v * 7 % 500
        self.vx = v * 13 % 300 - 150

    def bounce(self):
        b = False
        self.x += self.vx
        if self.x > 500:
            self.x = 500
            self.vx = -abs(self.vx)
            b = True
        if self.x < 0:
            self.x = 0
            self.vx = abs(self.vx)
            b = True
        return b


def run():
    bs = [None] * 100
    for i in range(100):
        bs[i] = Ball(i)
    n = 0
    for _ in range(50):
        for b in bs:
            if b.bounce():
                n += 1
    return n


print(run())
w = Ball(1)
w.vx = -2 ** 70
w.bounce()
print(w.vx, w.x)
m = Ball(2)
m.vx = -2 ** 63
m.x = -5
m.bounce()
print(m.vx, m.x)
q = Ball(3)
q.x = 900
q.vx = 2 ** 63
q.bounce()
print(q.vx, q.x)


def walk(xs):
    n = 0
    for b in xs:
        if b is None:
            n += 100
        elif b.bounce():
            n += 1
    return n


print(walk([Ball(4), None, Ball(5)]))
