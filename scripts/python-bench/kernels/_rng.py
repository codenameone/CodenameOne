# A seeded generator in a module of its own: the micro-kernels that use it
# measure a method call and an int field update across a module boundary.


class Gen:
    def __init__(self, seed):
        self.state = seed

    def step(self):
        self.state = (self.state * 1103 + 12345) & 32767
        return self.state
