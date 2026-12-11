# Calls whose arguments reach typed code only through dispatch the compiler
# follows: a registry of classes, a field holding one, a staticmethod called
# on the class or an instance, a zero-argument static factory and math
# functions bound by `from math import`. Each also runs with values of
# another type, which the generic versions take.
from math import sqrt, fabs as absf
import math


class Base:
    def loop(self, n):
        return self.work(n)


class A(Base):
    def work(self, n):
        return A._calc(n) + self._calc(n)

    @staticmethod
    def _calc(size):
        s = 0.0
        y = 0
        while y < size:
            s += 2.0 * y / size
            y += 1
        return s


class B(Base):
    def work(self, n):
        return n * 2


class C(Base):
    def work(self, n):
        return [n, n]


def pick(name):
    if name == "A":
        return A
    if name == "B":
        return B
    if name == "C":
        return C
    raise ValueError(name)


class Runner:
    def __init__(self, name):
        self.suite = pick(name)
        self.inner = 4

    def measure(self, bench):
        return bench.loop(self.inner)

    def go(self):
        return self.measure(self.suite())


class Body:
    def __init__(self, x):
        self.x = x


class System:
    def __init__(self):
        self.bodies = self._make()

    @staticmethod
    def _make():
        return [Body(1.0), Body(4.0), Body(9)]

    def norm(self):
        t = 0.0
        for b in self.bodies:
            d = b.x * b.x
            r = sqrt(d)
            t += r + absf(-d) + math.sqrt(d)
        return t


for name in ("A", "B", "C"):
    r = Runner(name)
    print(name, r.go())
    r.inner = 2.5
    print(name, r.go() if name != "A" else "float")
try:
    pick("D")
except ValueError as e:
    print("ValueError", e)
s = System()
print(s.norm())
s.bodies.append(Body(True))
print(s.norm())
print(A._calc(3), A()._calc(True))
print(sqrt(16), absf(-3), type(sqrt(4)).__name__)
