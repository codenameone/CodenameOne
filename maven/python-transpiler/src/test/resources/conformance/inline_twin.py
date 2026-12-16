# A method of int arithmetic on self's int fields (Bounce's Ball.bounce),
# called with no arguments: its fast twin is inlined at the call site,
# behind the patched test. Still right when a field holds a big int, an
# addition overflows a long, abs meets the smallest long, a bool method
# falls off its end, and for a method answering None called as a statement.
# Ball is never patched, so its calls inline; Patched is patched where the
# compiler sees it, so its calls stay calls.


class Ball:
    def __init__(self, x, v):
        self.x = x
        self.v = v

    def bounce(self):
        hit = False
        self.x += self.v
        if self.x > 500:
            self.x = 500
            self.v = -abs(self.v)
            hit = True
        if self.x < 0:
            self.x = 0
            self.v = abs(self.v)
            hit = True
        return hit

    def drift(self):
        self.x += self.v
        if self.x > 100:
            self.x -= 100

    def odd(self):
        self.x += 1
        if self.x > 3:
            return True


class Patched:
    def __init__(self):
        self.n = 0

    def step(self):
        self.n += 1
        return self.n > 2


def run(b, k):
    out = 0
    for _ in range(k):
        if b.bounce():
            out += 1
    return out


def main():
    b = Ball(10, 170)
    print(run(b, 20), b.x, b.v)
    big = Ball(2 ** 70, -1)
    print(run(big, 3), big.x, big.v)
    edge = Ball(9223372036854775807, 1)
    hit = edge.bounce()
    print(hit, edge.x, edge.v)
    low = Ball(-5, -9223372036854775807 - 1)
    hit = low.bounce()
    print(hit, low.x, low.v)
    d = Ball(50, 30)
    for _ in range(5):
        d.drift()
    print(d.x, d.v)
    o = Ball(0, 0)
    seen = []
    for _ in range(5):
        r = o.odd()
        seen.append(r)
    print(seen, o.x)
    p = Patched()
    Patched.step = lambda self: "patched"
    print(p.step(), p.n)


main()
