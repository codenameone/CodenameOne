# Micro: recursive backtracking over three boolean lists held in fields that
# start as None, tested and set through small methods (the shape of an
# n-queens search).
from _harness import measure


class Board:
    def __init__(self):
        self.cols = None
        self.up = None
        self.down = None

    def solve(self):
        self.cols = [True] * 8
        self.up = [True] * 16
        self.down = [True] * 16
        return self.place(0)

    def free(self, r, c):
        return self.cols[r] and self.up[c + r] and self.down[c - r + 7]

    def mark(self, r, c, v):
        self.cols[r] = v
        self.up[c + r] = v
        self.down[c - r + 7] = v

    def place(self, c):
        for r in range(8):
            if self.free(r, c):
                self.mark(r, c, False)
                if c == 7:
                    return True
                if self.place(c + 1):
                    return True
                self.mark(r, c, True)
        return False


def work(size):
    found = 0
    b = Board()
    for _ in range(size):
        if b.solve():
            found += 1
    return found


measure("mb_backtrack", work, 3000, 10)
