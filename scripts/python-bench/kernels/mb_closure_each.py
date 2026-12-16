# Micro: a closure handed to another module's for_each, testing each element
# with a method and appending to a vector it captured (the shape of a
# constraint solver's plan extraction).
from _harness import measure
from _vector import Vector


class Node:
    def __init__(self, s):
        self.s = s
        self.out = 0

    def ok(self):
        return self.s > 2


def make(n):
    v = Vector()
    for i in range(n):
        v.append(Node(i % 5))
    return v


def work(size):
    v = make(1000)
    cnt = 0
    for _ in range(size):
        acc = Vector()

        def each(c):
            if not c.ok():
                acc.append(c)

        v.for_each(each)
        cnt += acc.size()
    return cnt


measure("mb_closure_each", work, 1000, 10)
