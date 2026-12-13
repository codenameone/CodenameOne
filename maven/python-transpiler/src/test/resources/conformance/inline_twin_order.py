# A call site emitted before the method it calls: run() comes before
# class Later in the source, so the first pass over the bodies reaches the
# call before Later.step has a twin. The twin is still inlined there
# (ConformanceTest checks the generated Java holds the inlined block).


def run(b, k):
    out = 0
    for _ in range(k):
        if b.step():
            out += 1
    return out


def walk(b, k):
    for _ in range(k):
        b.slide()


class Later:
    def __init__(self, x, v):
        self.x = x
        self.v = v

    def step(self):
        self.x += self.v
        if self.x > 40:
            self.x -= 40
            return True
        return False

    def slide(self):
        self.x += self.v
        if self.x > 30:
            self.x -= 30


def main():
    b = Later(3, 7)
    print(run(b, 25), b.x, b.v)
    big = Later(2 ** 70, 1)
    print(run(big, 2), big.x)
    w = Later(1, 11)
    walk(w, 9)
    print(w.x, w.v)


main()
