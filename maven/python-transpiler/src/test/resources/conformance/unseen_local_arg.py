# A local given only values of no known type (a floor division of a field
# that holds ints and floats) must not widen the parameter it is passed to.
STEP = 1.0 * 2.0


class Cell:
    def __init__(self, x, y):
        self.x = x
        self.y = y

    def plus(self, other):
        return Cell(self.x + other.x, self.y + other.y)


class Probe:
    def __init__(self, x):
        self.x = x


def snap(p):
    xd = p.x // STEP
    x = STEP * xd
    if p.x < 0.0:
        x -= STEP
    return Cell(x, STEP * 2.0)


total = Cell(0.0, 0.0)
for v in [3, -3.5, 7.25, -1, 0]:
    total = total.plus(snap(Probe(v)))
print(total.x, total.y)
print(snap(Probe(5)).x, snap(Probe(-0.5)).x)
