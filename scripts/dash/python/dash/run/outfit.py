"""A runner's colours: the suit, the glowing trim and the armour shell. The
three heroes have their own; anyone else on the track wears one of the crowd's."""
from dash.util import i32


class Outfit:
    def __init__(self, id, suit, trim, shell):
        self.id = id
        self.suit = i32(suit)
        self.trim = i32(trim)
        self.shell = i32(shell)

    def ghost(self):
        """Washed out, for a replay's ghost."""
        return Outfit(self.id, mix(self.suit, 0xff9aa4b8, 0.65), mix(self.trim, 0xffffffff, 0.5),
                      mix(self.shell, 0xff9aa4b8, 0.6))


_CROWD = (
    ("crowd-slate", 0xff5d6b86, 0xffffb547, 0xff20263a),
    ("crowd-moss", 0xff4f7a5e, 0xfff4f1e8, 0xff1d2a24),
    ("crowd-plum", 0xff7a4f78, 0xff7dffd6, 0xff2a1d2a),
    ("crowd-sand", 0xffb59a6d, 0xff3fd0ff, 0xff3a3022),
)


def of(runnerId, fallback):
    if runnerId == "runner-nova":
        return Outfit(runnerId, 0xff6c4dff, 0xffc8ff3d, 0xff1a1440)
    if runnerId == "runner-kite":
        return Outfit(runnerId, 0xff0fb5a8, 0xffffe14d, 0xff0b2f33)
    if runnerId == "runner-dash" or (runnerId is None and fallback == 0):
        return Outfit("runner-dash", 0xffff5a3c, 0xff35e8ff, 0xff241326)
    c = _CROWD[abs(fallback) % len(_CROWD)]
    return Outfit(c[0], c[1], c[2], c[3])


def mix(a, b, k):
    r = int(((a >> 16) & 0xff) * (1 - k) + ((b >> 16) & 0xff) * k)
    g = int(((a >> 8) & 0xff) * (1 - k) + ((b >> 8) & 0xff) * k)
    bl = int((a & 0xff) * (1 - k) + (b & 0xff) * k)
    return i32(0xff000000 | (r << 16) | (g << 8) | bl)
