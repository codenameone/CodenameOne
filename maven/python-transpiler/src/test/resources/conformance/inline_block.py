# A method of a few stores into self's fields and their items (Queens'
# set_row_column), and a one-expression method answering an int: inlined at
# the call site, still right for big ints, overriding subclasses, a patched
# class, stores read back right after and an index out of range. Board's
# mark is overridden in a subclass and patched; Fast's is neither, so its
# calls inline (a patch the compiler sees keeps a method's calls as calls).


class Board:
    def __init__(self, n):
        self.rows = [True] * n
        self.diag = [True] * (2 * n)
        self.last = -1

    def mark(self, r, c, v):
        self.rows[r] = v
        self.diag[c + r] = v
        self.last = c

    def at(self, r, c):
        return self.last + r + c

    def place(self, c):
        out = []
        for r in range(4):
            self.mark(r, c, False)
            out.append(self.rows[r])
            out.append(self.diag[c + r])
            self.mark(r, c, True)
            n = self.at(r, c)
            out.append(n)
        return out

    def probe(self, r, c):
        try:
            self.mark(r, c, False)
            return self.rows, self.last
        except IndexError:
            return "index", self.last


class Fast:
    def __init__(self, n):
        self.rows = [True] * n
        self.diag = [True] * (2 * n)
        self.last = -1

    def mark(self, r, c, v):
        self.rows[r] = v
        self.diag[c + r] = v
        self.last = c

    def at(self, r, c):
        return self.last + r + c

    def place(self, c):
        out = []
        for r in range(4):
            self.mark(r, c, False)
            out.append(self.rows[r])
            out.append(self.diag[c + r])
            self.mark(r, c, True)
            n = self.at(r, c)
            out.append(n)
        return out

    def probe(self, r, c):
        try:
            self.mark(r, c, False)
            return self.rows, self.last
        except IndexError:
            return "index", self.last



class Logged(Board):
    def mark(self, r, c, v):
        self.last = 100 + r


b = Board(4)
print(b.place(2))
print(b.last, b.rows, b.diag)
print(Logged(4).place(1))
print(b.probe(2 ** 70, 0))
print(b.probe(-1, 1))
print(b.probe(1, 9))
big = 2 ** 80
print(b.probe(big - big + 2, 1))
print(b.place(big - big + 1))
Board.mark = lambda self, r, c, v: setattr(self, "last", 50 + r)
print(b.place(1))

p = Fast(4)
print(p.place(2))
print(p.last, p.rows, p.diag)
print(p.probe(2 ** 70, 0))
print(p.probe(-1, 1))
print(p.probe(1, 9))
print(p.probe(big - big + 2, 1))
print(p.place(big - big + 1))
print(p.at(1, 2))
