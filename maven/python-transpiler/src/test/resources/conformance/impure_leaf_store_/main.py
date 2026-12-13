# An assignment whose value is arithmetic over a call of another module's
# method that changes state (Bounce's `self._x = random.next() % 500`): the
# call is hoisted ahead of the statement as an unboxed pair, still once and
# in order, and a big result still takes the generic way.
from rng import Rng


class Ball:
    def __init__(self, r):
        self.x = r.next() % 500
        self.y = r.next() % 500
        self.vx = (r.next() % 300) - 150
        self.big = r.huge() % 1000003
        self.neg = -r.next() % 7


def main():
    r = Rng()
    balls = [Ball(r) for _ in range(5)]
    for b in balls:
        print(b.x, b.y, b.vx, b.big, b.neg)
    print(r.calls, r.seed)
    total = r.next() % 1000
    total = total + r.next() % 1000
    print(total, r.calls)


main()
