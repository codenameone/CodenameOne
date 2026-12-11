# A field of another module's class, read by a method before the only call
# that stores into it is walked: what the method returns must stay an int,
# and stay right when a big int or a float reaches the field.
from counter import Counter


class Dot:
    def __init__(self, c):
        self.x = c.step() % 400
        self.v = c.step() % 200 - 100

    def move(self):
        self.x += self.v
        if self.x < 0:
            self.x = 0
            self.v = abs(self.v)
        return self.x


def run(seed):
    c = Counter(seed)
    dots = [Dot(c) for _ in range(5)]
    return [d.move() for d in dots]


print(run(4242))
print(run(2 ** 70))
big = Counter(2 ** 80)
print(big.state > 2 ** 64, big.step())
f = Counter(1.5)
try:
    f.step()
except TypeError as e:
    print("TypeError", e)
