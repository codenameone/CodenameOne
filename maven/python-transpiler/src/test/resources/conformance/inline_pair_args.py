# A one-expression predicate called with int arguments that may be big ints
# (Queens' get_row_column): inlined at the call site, still right for big
# ints, overriding subclasses, a patched class and an index out of range.


class Board:
    def __init__(self, n):
        self.rows = [True] * n
        self.diag = [True] * (2 * n)

    def free(self, r, c):
        return self.rows[r] and self.diag[c + r]

    def scan(self, c):
        out = []
        for r in range(4):
            out.append(self.free(r, c))
        return out

    def probe(self, r, c):
        try:
            return self.free(r, c)
        except IndexError:
            return "index"


class Blocked(Board):
    def free(self, r, c):
        return False


b = Board(4)
b.rows[1] = False
b.diag[5] = False
print(b.scan(2))
print(b.scan(0))
print(Blocked(4).scan(1))
print(b.probe(2 ** 70, 0))
print(b.probe(-1, 0))
print(b.probe(3, 2 ** 64 - 2 ** 64 + 3))
big = 2 ** 80
print(b.probe(big - big + 2, 1))
Board.free = lambda self, r, c: "patched"
print(b.scan(1))


class Grid:
    def __init__(self):
        self.cells = [True, False, True]

    def ok(self, r, c):
        return self.cells[r] and self.cells[c - r]

    def walk(self, c, k):
        n = 0
        for r in range(k):
            if self.ok(r, c):
                n += 1
        return n


g = Grid()
try:
    g.walk(2, 5)
except IndexError:
    print("index")
print(g.walk(1 + 2 ** 70 - 2 ** 70, 2))
Grid.ok = lambda self, r, c: r > 1
print(g.walk(2, 5))
print(g.walk(2 ** 70, 5))


# Never patched, so these calls take the inlined path.
class Plain:
    def __init__(self, n):
        self.rows = [True] * n
        self.diag = [True] * (2 * n)

    def free(self, r, c):
        return self.rows[r] and self.diag[c + r]

    def scan(self, c):
        out = []
        for r in range(4):
            out.append(self.free(r, c))
        return out

    def probe(self, r, c):
        try:
            if self.free(r, c):
                return "free"
            return "taken"
        except IndexError:
            return "index"


p = Plain(4)
p.rows[1] = False
p.diag[5] = False
print(p.scan(2))
print(p.scan(0))
print(p.probe(2 ** 70, 0))
print(p.probe(-1, 0))
print(p.probe(big - big + 2, 1))
print(p.probe(9, 0))
