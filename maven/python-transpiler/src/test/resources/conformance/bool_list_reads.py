# Reads of a list built as [True] * n, tested for truth: the packed byte
# path, a list whose elements were replaced with non-bools, a list
# subclass, and an index that falls outside the list.
class Truthy:
    def __init__(self, v):
        self.v = v

    def __bool__(self):
        print("bool called", self.v)
        return self.v

    def __repr__(self):
        return "Truthy(%s)" % self.v


class Board:
    def __init__(self, n):
        self.rows = [True] * n
        self.diag = [True] * (2 * n)

    def free(self, r, c):
        return self.rows[r] and self.diag[c + r]

    def mark(self, r, c, v):
        self.rows[r] = v
        self.diag[c + r] = v


b = Board(4)
print(b.free(1, 2))
b.mark(1, 2, False)
print(b.free(1, 2), b.free(0, 0))
b.rows[0] = 0
print(b.free(0, 0))
b.rows[0] = "x"
print(b.free(0, 0))
b.rows[0] = Truthy(False)
print(b.free(0, 0))
b.rows[0] = Truthy(True)
print(b.free(0, 0))
b.rows[0] = []
print(b.free(0, 0))
print(b.free(-1, 1))
try:
    print(b.free(9, 0))
except IndexError as e:
    print("IndexError", e)
b.rows = [1, 0, None, True]
print([b.free(i, 0) for i in range(4)])
print(b.free(2 ** 70 - 2 ** 70 + 3, 0))
