# A parallel assignment over guessed locals: `lo, hi = hi, lo` must swap
# both the typed value and the object that replaces it when a guess misses.
# Found by AWFY CD, whose _is_in_voxel swapped its bounds this way and lost
# every voxel an aircraft moving towards smaller y crossed.


class Vec:
    def __init__(self, x, y):
        self.x = x
        self.y = y


class Motion:
    def __init__(self, one, two):
        self.one = one
        self.two = two


class Bag:
    def __init__(self):
        self.items = []

    def add(self, x):
        self.items.append(x)

    def at(self, i):
        return self.items[i]


def bounds(m):
    y0 = m.one.y
    yv = m.two.y - m.one.y
    lo = (0.5 - y0) / yv
    hi = (2.5 - y0) / yv
    if yv < 0.0:
        lo, hi = hi, lo
    return lo, hi


def rotate(m):
    a = m.one.x
    b = m.one.y
    c = m.two.x
    a, b, c = b, c, a
    return a, b, c


direct = Motion(Vec(0.0, 2.0), Vec(0.5, 1.5))
print(bounds(direct), rotate(direct))
numbers = Bag()
for n in (1.0, 2.0, 3.0, 1.0, 4, 9):
    numbers.add(n)
moved = Motion(Vec(numbers.at(0), numbers.at(1)), Vec(numbers.at(2), numbers.at(3)))
print(bounds(moved), rotate(moved))
ints = Motion(Vec(numbers.at(4), numbers.at(5)), Vec(numbers.at(2), numbers.at(3)))
print(bounds(ints), rotate(ints))
