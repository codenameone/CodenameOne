# `%` of an int a typed method returned: Python's floor remainder, whose
# sign follows the divisor, for every sign pair, plus a zero divisor.


class Gen:
    def __init__(self, v: int):
        self.v = v

    def next(self) -> int:
        self.v = self.v * 7 - 30
        return self.v


def by_const(g: Gen) -> int:
    return g.next() % 10 + 1


def by_neg_const(g: Gen) -> int:
    return g.next() % -7


def by_var(g: Gen, d: int) -> int:
    return g.next() % d


g = Gen(3)
print([by_const(g) for _ in range(6)])
g = Gen(3)
print([by_neg_const(g) for _ in range(6)])
for d in (3, -3, 1, -1, 2 ** 40, -(2 ** 40)):
    g = Gen(2)
    print(d, [by_var(g, d) for _ in range(5)])
for d in (7, -7):
    g = Gen(10)
    print(d, [by_var(g, d) for _ in range(5)])
g = Gen(5)
print(Gen(1).next() % (2 ** 70), Gen(1).next() % -(2 ** 70))
try:
    by_var(g, 0)
except ZeroDivisionError as e:
    print("ZeroDivisionError", e)
