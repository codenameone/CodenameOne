# A small method with control flow called on a typed receiver: its body is
# lowered in place at the call, each return a store and a break (Richards'
# run_task in schedule). Early returns, a raise from the inlined body, a
# local that shares the caller's name, an override and a patched class must
# behave as the call did.


class Packet:
    def __init__(self, link, kind):
        self.link = link
        self.kind = kind


class Task:
    def __init__(self, name, waiting):
        self.name = name
        self.waiting = waiting
        self.input = None
        self.count = 0
        self.next = None

    def step(self):
        if self.waiting:
            message = self.input
            if message is None:
                return self
            self.input = message.link
            if self.input is None:
                self.waiting = False
            else:
                self.count += 1
        else:
            message = None
        self.count += 1
        return self.next

    def classify(self, n):
        if n < 0:
            raise ValueError("negative " + self.name)
        if n == 0:
            return "zero"
        elif n < 10:
            return "small"
        return "big"


class Other(Task):
    def classify(self, n):
        return "other"


class Gate:
    def __init__(self, name):
        self.name = name
        self.seen = 0

    def check(self, n):
        self.seen += 1
        if n < 0:
            raise ValueError("negative " + self.name)
        if n == 0:
            return "zero"
        elif n < 10:
            return "small"
        return "big"


def gate(g, n):
    kind = g.check(n)
    return kind


def patched_check(self, n):
    return "patched " + str(n)


class Sched:
    def __init__(self):
        self.current = None
        self.trace = []

    def run(self, task):
        message = "caller's"
        self.current = task.step()
        self.trace.append(message)
        return self.current


def label(t, n):
    kind = t.classify(n)
    return kind


def main():
    a = Task("a", True)
    b = Task("b", False)
    a.next = b
    b.next = a
    a.input = Packet(Packet(None, 2), 1)
    s = Sched()
    t = a
    for _ in range(7):
        t = s.run(t)
        print(t.name, a.count, b.count, a.waiting)
    print(s.trace[0], len(s.trace))
    for n in (-1, 0, 5, 50):
        try:
            print(label(a, n))
        except ValueError as e:
            print("raised", e)
    print(label(Other("o", False), 3))
    g = Gate("g")
    for n in (-1, 0, 5, 50):
        try:
            print(gate(g, n))
        except ValueError as e:
            print("raised", e)
    print(g.seen)
    Gate.check = patched_check
    print(gate(g, 4), g.seen)


main()
