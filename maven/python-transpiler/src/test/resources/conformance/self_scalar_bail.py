class Ball:
    def __init__(self, x, dx):
        self.x = x
        self.dx = dx
        self.n = 0

    def step(self):
        self.n += 1
        self.x = self.x + self.dx
        if self.x > 100:
            self.dx = -abs(self.dx)
            return True
        if self.x < -100:
            self.dx = abs(self.dx)
            return True
        return False

    def flag(self):
        if self.n > 2:
            return True
        return False

b = Ball(0, 30)
print([b.step() for _ in range(10)], b.x, b.dx, b.n)
big = Ball(2**62, 2**62)
print(big.step(), big.x, big.dx, big.n)
huge = Ball(2**70, -1)
print(huge.step(), huge.x, huge.dx)
m = Ball(0, -(2**63))
print(m.step(), m.x, m.dx)
m.x = -50
print(m.step(), m.x, m.dx)
f = Ball(1, 1)
print(f.flag(), [f.step() for _ in range(3)], f.flag())
