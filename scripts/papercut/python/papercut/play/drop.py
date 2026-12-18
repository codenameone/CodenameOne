"""A drop of ink a creature leaves when it is cut up. Fly through it and the
multiplier goes up by one; leave it and it soaks into the page."""

LIFE = 7.0


class Drop:
    def __init__(self):
        self.x = 0.0
        self.y = 0.0
        self.vx = 0.0
        self.vy = 0.0
        self.life = LIFE
        self.dead = False
