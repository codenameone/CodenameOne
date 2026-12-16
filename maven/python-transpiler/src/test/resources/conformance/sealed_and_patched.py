# A program where one class's method is replaced at run time, through a
# variable holding the class, while another class is never written: the
# patch must be honoured by every typed call, the untouched class's calls
# need no patched test.


class Counter:
    def __init__(self):
        self.n = 0

    def bump(self):
        self.n = self.n + 1
        return self.n


class Meter:
    def __init__(self):
        self.n = 0

    def bump(self):
        self.n = self.n + 2
        return self.n


class Stable:
    def __init__(self):
        self.n = 0

    def tick(self):
        self.n = self.n + 3
        return self.n


def drive(c, k):
    t = 0
    for _ in range(k):
        t = t + c.bump()
    return t


def run_stable(s, k):
    t = 0
    for _ in range(k):
        t = t + s.tick()
    return t


def triple(self):
    self.n = self.n + 100
    return self.n


print(drive(Counter(), 3), drive(Meter(), 3), run_stable(Stable(), 3))
holder = [Meter]
target = holder[0]
target.bump = triple
print(drive(Counter(), 3), drive(Meter(), 3), run_stable(Stable(), 3))
