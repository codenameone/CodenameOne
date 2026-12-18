"""The characters at the table. Every opponent is one of these: a name, a way
of playing, a look the view paints, and a mouth.

They are original characters, and the humor is theirs: what they say follows
what just happened to them, so a bad beat, a fold to a min-raise and a fifth
straight shove each get the line they deserve."""
from java.com.codenameone.examples.tells.poker import Personality


class Character:
    """One character: ``color`` is the lacquer of their seat token."""

    def __init__(self, name, style, color, cigar):
        self.name = name
        self.style = style
        self.color = color
        self._cigar = cigar

    def smokes(self):
        """True for the one who smokes. The view puts the smoke where his
        cigar is."""
        return self._cigar


# Cigar Sal always sits at the table: somebody has to be the smoke.
SAL = Character("Cigar Sal", Personality.SHARK, 0xff4a1e2a, True)

_OTHERS = [
    Character("Grandma Bluff", Personality.MANIAC, 0xff4b3a6b, False),
    Character("Lucky Lou", Personality.CALLING_STATION, 0xff1f4d3a, False),
    Character("The Accountant", Personality.ROCK, 0xff2c3442, False),
    Character("Disco Dave", Personality.MANIAC, 0xff7a5a22, False),
    Character("Slow-Roll Rhonda", Personality.SHARK, 0xff1d2b4f, False),
    Character("Captain Fold", Personality.ROCK, 0xff1b2436, False),
    Character("Professor Tilt", Personality.CALLING_STATION, 0xff4e3b2a, False),
    Character("Moneybags Mo", Personality.SHARK, 0xff17402f, False),
]


def table(seats, random):
    """The opponents for a table of ``seats``: Sal and a seeded draw of the
    rest, so a daily table is the same table for everybody. Seat 0, yours,
    is None."""
    pool = list(_OTHERS)
    for i in range(len(pool) - 1, 0, -1):
        j = random.nextInt(i + 1)
        t = pool[i]
        pool[i] = pool[j]
        pool[j] = t
    out = [None] * seats
    nxt = 0
    for i in range(1, seats):
        # Sal sits two to your left, where his smoke drifts across the
        # table toward you.
        if i == 2:
            out[i] = SAL
        else:
            out[i] = pool[nxt]
            nxt += 1
    return out


def _javaHash(s):
    """Java's String.hashCode, so a name gets the same colour as in Java."""
    h = 0
    for ch in s:
        h = (31 * h + ord(ch)) & 0xffffffff
    return h


def byName(name, bot):
    """The character for a name from the server, so an online bot gets a
    face; a person gets a token colour made from their name."""
    if bot:
        if SAL.name == name:
            return SAL
        for c in _OTHERS:
            if name is not None and name.startswith(c.name):
                return c
    h = 0 if name is None else _javaHash(name)
    colors = [0xff1d2b4f, 0xff4a1e2a, 0xff1f4d3a, 0xff2c3442, 0xff4b3a6b, 0xff4e3b2a]
    return Character("?" if name is None else name, Personality.CALLING_STATION,
                     colors[(h >> 7) % len(colors)], False)


# ---- the mouths --------------------------------------------------------

# Things to say. Each moment has lines, and a character says one of them
# only sometimes, so the table does not narrate every chip.
WON_BIG = [
    "Read 'em and weep!", "That's what we in the business call 'money'.",
    "I'd like to thank my mother, and also your chips.", "Ship it!",
    "Was that a tell or are you just happy to see me?",
]
LOST_BIG = [
    "I've been robbed!", "The river hates me personally.", "I'm calling my lawyer.",
    "That card had no business being there.", "I'm not mad. I'm writing it down.",
]
FOLDED = [
    "Too rich for my blood.", "I fold. Strategically.", "Nope.",
    "I was going to win that, but I'm feeling generous.", "These cards were born tired.",
]
SHOVED = [
    "All of it. Every chip.", "I'm all in, and I regret nothing!", "Let's dance.",
    "Mama needs a new pair of shoes.",
]
SAL_SMOKES = [
    "*puff* Nice hand you got there. Shame if somethin' happened to it.",
    "*puff* Kid, your face is talkin'.", "*puff* I've seen better bluffs at a funeral.",
    "*puff* Don't mind the smoke. Mind the river.",
]
YOU_SHOVED = [
    "Bold. Very bold. Possibly stupid.", "Somebody had their coffee.",
    "Is this a cry for help?",
]
YOU_FOLDED_SMALL = [
    "You folded to a min-raise? Brave.", "Fold city, population: you.",
    "Somebody's playing scared.",
]
YOU_REBOUGHT = [
    "Back for more? I like you.", "The ATM is that way. Oh, you found it.",
    "Fresh chips! Fresh victim!",
]
YOU_BUSTED = [
    "Don't let the door hit your empty wallet.", "Thanks for the donation!",
    "Come back when you've got chips. Or a poker face.",
]
