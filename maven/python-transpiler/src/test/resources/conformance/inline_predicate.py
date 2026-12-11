class State:
    def __init__(self):
        self.holding = False
        self.waiting = True
        self.pending = False

    def blocked(self):
        return self.holding or (not self.pending and self.waiting)


class Runner:
    def __init__(self, state):
        self.state = state

    def step(self):
        if self.state.blocked():
            return "blocked"
        return "runs"


r = Runner(State())
out = [r.step()]
r.state.pending = True
out.append(r.step())
State.blocked = lambda self: True
out.append(r.step())
print(out)
