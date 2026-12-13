# A classmethod factory `cls()` called on a base class and on a subclass,
# directly and through an instance: each call builds an instance of the
# class it was called on, and the subclass override runs on what the
# subclass's call built.


class State:
    def __init__(self):
        self.on = False

    def running(self):
        self.on = True
        return self

    def tag(self):
        return "state"

    @classmethod
    def make(cls):
        return cls().running()


class Block(State):
    def tag(self):
        return "block"


def tags(xs):
    out = []
    for x in xs:
        out.append(x.tag())
    return out


a = State.make()
b = Block.make()
c = b.make()
print(tags([a, b, c]), a.on, b.on, type(c).__name__)
