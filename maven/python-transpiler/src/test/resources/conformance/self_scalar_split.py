# The typed entry of a method with a scalar twin is the twin plus a call to
# the full body: every path out of the twin must still reach that body.
class Ball:
    def __init__(self, x, dx):
        self.x = x
        self.dx = dx

    def bounce(self):
        self.x = self.x + self.dx
        if self.x > 50:
            self.x = 50
            self.dx = -abs(self.dx)
            return True
        if self.x < 0:
            self.x = 0
            self.dx = abs(self.dx)
            return True
        return False

    def move(self):
        self.x = self.x + self.dx
        if self.x > 50:
            self.dx = -abs(self.dx)


def run(balls, n):
    hits = 0
    for _ in range(n):
        for b in balls:
            if b.bounce():
                hits += 1
            b.move()
    return hits


balls = [Ball(i * 7, i % 5 + 1) for i in range(6)]
print(run(balls, 40), [(b.x, b.dx) for b in balls])

# Overflow in the middle of the warmed-up loop: the twin bails to the body.
balls[2].dx = 2**63 - 1
print(run(balls, 3), balls[2].x, balls[2].dx)

# A non-int field: the twin refuses, the full body raises.
balls[3].x = "s"
try:
    run(balls, 1)
except TypeError as e:
    print("TypeError")
balls[3].x = 4


# Patched after warm-up: the new method is called from then on.
def bounce2(self):
    self.x = 1
    return True


Ball.bounce = bounce2
print(run(balls, 2), [b.x for b in balls])
