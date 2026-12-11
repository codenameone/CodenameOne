class Rng:
    def __init__(self):
        self.seed = 74755
        self.calls = 0

    def next(self):
        self.calls += 1
        self.seed = ((self.seed * 1309) + 13849) & 65535
        return self.seed

    def huge(self):
        # A big int back: the hoisted arithmetic takes the generic way.
        self.calls += 1
        return self.seed * 10 ** 30
