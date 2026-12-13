# A method called on a receiver read from a field, the call the whole
# statement's value: the receiver goes to a local and the common path calls
# the typed method directly (Richards' self._current_task.run_task()).


class Task:
    def __init__(self, name, sched):
        self.name = name
        self.sched = sched
        self.link = None
        self.runs = 0

    def run(self):
        # The callee rewrites the very field the caller read the receiver from.
        self.runs += 1
        self.sched.current = self.link
        return self.link

    def describe(self):
        return self.name + ":" + str(self.runs)


class Loud(Task):
    def shout(self):
        return self.name.upper()


class Sched:
    def __init__(self):
        self.current = None
        self.alias = None
        self.log = []

    def walk(self):
        n = 0
        while self.current is not None:
            self.log.append(self.current.describe())
            self.current = self.current.run()
            n += 1
        return n

    def via_alias(self):
        # The field is changed through another reference to the same object.
        self.alias.current = self.current.link
        return self.current.describe()

    def ret(self):
        return self.current.describe()


    def start(self, names, loud):
        first = Loud(names[0], self) if loud else Task(names[0], self)
        prev = first
        for nm in names[1:]:
            t = Loud(nm, self) if loud else Task(nm, self)
            prev.link = t
            prev = t
        self.current = first

    def clear(self):
        self.current = None


s = Sched()
s.alias = s
s.start(["a", "b", "c"], False)
print(s.walk(), s.log)

s.start(["x", "y"], True)
print(s.via_alias(), s.ret())

s.start(["p", "q"], False)
Task.describe = lambda self: "patched " + self.name
print(s.walk(), s.log[-2:])

s.clear()
try:
    s.ret()
except AttributeError:
    print("AttributeError")
