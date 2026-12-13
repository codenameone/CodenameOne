class State:
    def __init__(self):
        self.on = False
        self.held = False
        self.item = None

    def run(self):
        self.on = self.held = True
        return self

    def hold(self, v):
        self.held = v

    def put(self, x):
        self.item = x


class Task(State):
    def __init__(self, n):
        super().__init__()
        self.n = n

    def step(self, flag, other):
        r = self.run()
        self.hold(flag)
        self.put(other)
        return r is self


def main():
    a = Task(1)
    b = Task(2)
    print(a.step(False, b), a.on, a.held, a.item is b)
    print(b.step(True, None), b.on, b.held, b.item)

    def patched_run(self):
        self.on = False
        return self

    State.run = patched_run
    print(a.step(True, a), a.on, a.held, a.item is a)


main()
