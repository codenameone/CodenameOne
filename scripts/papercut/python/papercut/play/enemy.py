"""One creature on the sheet. Every kind shares one class and differs only in
how the arena steers it; the fields are plain attributes because the arena
and the view are the only readers."""

# Folds toward the quill and keeps folding: the simplest chaser.
DART = 0
# Drifts and bounces, spinning; harmless alone, deadly in a crowd.
PINWHEEL = 1
# Glides in curves; cut it and it unfolds into two cranelets.
CRANE = 2
# What a crane leaves behind: small, fast, orbiting.
CRANELET = 3
# Lines up with the quill, then snips across the sheet in a straight dash.
SNIPPER = 4
# A pool of ink that pulls everything toward it, and bursts into darts
# when it has drunk too much.
INKWELL = 5
# The gate of the Fold mode: a strip of paper that bursts when the quill
# flies between its ends.
GATE = 6

KINDS = 7

# Collision radius, by kind, in sheet units.
RADIUS = [18.0, 22.0, 28.0, 14.0, 22.0, 34.0, 60.0]
# Points, by kind, before the multiplier.
POINTS = [50, 25, 100, 50, 150, 200, 0]
# Hits it takes, by kind.
HP = [1, 1, 1, 1, 2, 12, 1]
# The paper colour, by kind, which the bursts and the ink stains take.
COLOUR = [0xe24a3c, 0xf4b434, 0x8c70c4, 0x8c70c4, 0xe86034, 0x262c42, 0x40a0c4]

# How long a creature takes to be drawn onto the page before it moves;
# the arena's SPAWN_TIME, kept here so the creature needs no import of it.
SPAWN_TIME = 0.9


class Enemy:
    def __init__(self):
        self.kind = DART
        self.x = 0.0
        self.y = 0.0
        self.vx = 0.0
        self.vy = 0.0
        # Facing, in degrees clockwise from the +x axis.
        self.angle = 0.0
        self.r = 0.0
        self.hp = 0
        # Seconds since it was drawn in. Under SPAWN_TIME it is still being
        # drawn, harmless and untouchable.
        self.age = 0.0
        # Per kind scratch: the snipper's phase timer, the inkwell's fill.
        self.t = 0.0
        self.u = 0.0
        self.dead = False

    def set(self, kind, x, y):
        self.kind = kind
        self.x = x
        self.y = y
        self.vx = 0.0
        self.vy = 0.0
        self.angle = 0.0
        self.r = RADIUS[kind]
        self.hp = HP[kind]
        self.age = 0.0
        self.t = 0.0
        self.u = 0.0
        self.dead = False
        return self

    def live(self):
        """True once drawn in fully, when it collides and can be shot."""
        return self.age >= SPAWN_TIME and not self.dead
