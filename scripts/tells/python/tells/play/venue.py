"""Where the game is played. Each venue is a wall, a floor, a felt, a sign
and a light, all painted in code by ``paint``."""


class Venue:
    def __init__(self, name, sign, wallTop, wallBottom, wallPattern, felt, rail, floor, neon, haze):
        self.name = name
        # The sign over the table.
        self.sign = sign
        self.wallTop = wallTop
        self.wallBottom = wallBottom
        # A style number, kept for venues that want a pattern of their own.
        self.wallPattern = wallPattern
        self.felt = felt
        self.rail = rail
        self.floor = floor
        self.neon = neon
        # How thick the smoke hangs, 0 to 1.
        self.haze = haze


BACK_ROOM = Venue("The Back Room", "no tells allowed",
                  0xff1a1f26, 0xff07090c, 0, 0xff0f6b47, 0xff2a1a14, 0xff07090c, 0xffff4d7a, 1.0)
RIVERBOAT = Venue("The Riverboat", "River Queen",
                  0xff2a1418, 0xff0c0607, 1, 0xff6e1a26, 0xff24150f, 0xff0c0607, 0xffffc46b, 0.6)
MOON = Venue("Moon Casino", "low gravity, high stakes",
             0xff0f1630, 0xff04060d, 2, 0xff17407a, 0xff1b1e26, 0xff04060d, 0xff56d8ff, 0.25)
KITCHEN = Venue("Grandma's Kitchen", "no betting on the cookies",
                0xff1b2420, 0xff080b0a, 3, 0xff1f5f4a, 0xff2b1d16, 0xff080b0a, 0xffffa15c, 0.15)

ALL = [BACK_ROOM, RIVERBOAT, MOON, KITCHEN]


def forMode(mode, seed):
    """The venue for a mode: the trainer is a quiet room, the daily table
    moves through the week."""
    from tells.play import table
    if mode == table.TRAINER:
        return BACK_ROOM
    # Java's seed >>> 8: the seed's 64 bits read as unsigned.
    return ALL[((seed & 0xffffffffffffffff) >> 8) % len(ALL)]
