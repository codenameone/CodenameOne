class Counter:
    def __init__(self, seed):
        self.state = seed

    def step(self):
        self.state = (self.state * 1103 + 12345) & 32767
        return self.state
