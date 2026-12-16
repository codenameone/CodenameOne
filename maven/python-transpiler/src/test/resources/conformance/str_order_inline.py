# Typed str comparisons against literals, ord in line, bool methods
# expanded in place, and a list repeated by an untyped count.
import sys


class Cur:
    def __init__(self, ch):
        self.ch = ch

    def digit(self):
        return self.ch is not None and "0" <= self.ch <= "9"

    def raw_digit(self):
        return "0" <= self.ch <= "9"

    def space(self):
        return self.ch == " " or self.ch == "\n"

    def word(self):
        return "ab" <= self.ch < "b"


class Grid:
    def __init__(self, n):
        self.n = n
        self.cells = [True] * (2 * n)
        self.used = 0

    def free(self, r, c):
        return self.cells[r] and self.cells[c + r] and self.cells[c - r + self.n - 1]

    def take(self, r, v):
        self.cells[r] = v


def chars():
    out = []
    for ch in ["5", "0", "9", "a", "", "55", "/", ":", "é", "\U0001F600", None]:
        c = Cur(ch)
        try:
            out.append((ch, c.digit(), c.space()))
        except TypeError as e:
            out.append((ch, "TypeError"))
        try:
            out.append(c.raw_digit())
        except TypeError:
            out.append("raw TypeError")
        try:
            out.append(c.word())
        except TypeError:
            out.append("word TypeError")
    print(out)


def ords():
    r = []
    for s in ["A", "é", "\U0001F600", "ab", None, ""]:
        try:
            r.append(ord(s))
        except TypeError as e:
            r.append("TypeError")
    c = Cur("z")
    r.append(ord(c.ch) - 48)
    print(r)


def grid(n):
    g = Grid(n)
    print(len(g.cells), g.free(0, 1), g.free(1, 0))
    g.take(1, False)
    print(g.free(1, 0), g.free(0, 0))
    try:
        g.free(0, 3 * n)
    except IndexError:
        print("IndexError")

    def patched(self, r, c):
        return "patched"

    Grid.free = patched
    print(g.free(0, 1))


chars()
ords()
grid(int(sys.argv[1]) if len(sys.argv) > 1 else 3)
