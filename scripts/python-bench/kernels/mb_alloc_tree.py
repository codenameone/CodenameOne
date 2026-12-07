# Micro: a recursive method that allocates lists of None and fills them with
# its own results, counting calls in a field (the shape of a storage stress).
from _harness import measure
from _random import Gen


class Builder:
    def __init__(self):
        self.made = 0

    def build(self, depth, g):
        self.made += 1
        if depth == 1:
            return [None] * (g.step() % 8 + 1)
        node = [None] * 4
        for i in range(4):
            node[i] = self.build(depth - 1, g)
        return node


def work(size):
    t = 0
    for _ in range(size):
        b = Builder()
        b.build(7, Gen(99))
        t += b.made
    return t


measure("mb_alloc_tree", work, 60, 10)
