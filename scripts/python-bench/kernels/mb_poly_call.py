# Micro: one call site reaching three overrides of a method in turn, each
# storing a field read right after (the shape of a solver's execute loop).
from _harness import measure
from _vector import Vector


class Base:
    def __init__(self, s):
        self.s = s
        self.out = 0

    def run(self):
        pass


class A(Base):
    def run(self):
        self.out = self.s + 1


class B(Base):
    def run(self):
        self.out = self.s * 2


class C(Base):
    def run(self):
        self.out = 7


def work(size):
    v = Vector()
    for i in range(1000):
        k = i % 3
        v.append(A(i % 5) if k == 0 else (B(i % 5) if k == 1 else C(i % 5)))
    items = v.items
    n = v.size()
    t = 0
    for _ in range(size):
        for i in range(n):
            c = items[i]
            c.run()
            t += c.out
    return t


measure("mb_poly_call", work, 1000, 10)
