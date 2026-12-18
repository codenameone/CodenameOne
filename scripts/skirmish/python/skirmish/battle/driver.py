"""Where a battle's ticks come from. The renderer asks whether it may step,
steps, and draws; a driver decides which commands the step sees.

- ``PracticeDriver``: offline, against the rules' own bot, every tick at once.
- ``OnlineDriver``: lockstep with the server, never past the tick it allows.
- ``ReplayDriver``: a finished match's log, at any speed, seekable.
- ``MissionDriver``: a Forge mission, with its story and scripted waves.
- ``TutorialDriver``: the training battle, which can hold time still.

All of them run the same ``Match`` -- the class the server runs -- which is
why a unit changed in the shared simulation code is changed in every one."""
from java.com.codenameone.examples.skirmish.api import GameProtocol
from java.com.codenameone.examples.skirmish.rules import Arena, Bot, CardDef, Cards, Command, Deck, Match, Replay
from java.com.codenameone.examples.skirmish.rules.forge import MissionRun
from java.java.lang import Long
from java.java.util import ArrayList

from skirmish.net import gamelink


class Driver:
    """The base: the match, the log of commands it is fed, and the seat drawn
    at the bottom of the screen."""

    def __init__(self):
        self._match = None
        # A Java list: Match.step appends to it and reads from it.
        self.log = ArrayList()
        self._me = 0

    def me(self):
        """The seat drawn at the bottom of the screen."""
        return self._me

    def match(self):
        return self._match

    def name(self, seat):
        return "You" if seat == self._me else "Opponent"

    def canStep(self):
        """Whether the next tick may be simulated now."""
        return False

    def step(self):
        """Simulates one tick."""
        self._match.step(self.log)

    def play(self, card, x, y):
        """The player asks to play ``card`` at (x, y). The driver decides
        when -- or whether -- it happens."""

    def interactive(self):
        """Whether the player at the bottom can play cards at all (not in a
        replay)."""
        return True

    def speedPercent(self):
        """How many ticks to simulate per tick of wall time; the replay
        viewer speeds up and slows down."""
        return 100

    def finished(self):
        """Called once when the match is over."""

    def dispose(self):
        pass


class PracticeDriver(Driver):
    """Offline practice: the whole match runs on the device, against ``Bot``,
    the same bot the server seats when nobody else is queued. No network at
    all."""

    def __init__(self, seed, deck):
        super().__init__()
        self._seed = seed
        self._deck = deck
        self._me = 0
        self._match = Match(seed, deck, Deck.starter())
        self._bot = Bot(1, seed ^ 0x5DEECE66D)

    def canStep(self):
        return not self._match.isOver()

    def step(self):
        c = self._bot.decide(self._match, 1)
        if c is not None:
            self.log.add(c)
        Driver.step(self)

    def play(self, card, x, y):
        # A tick ahead, like the server's input delay but shorter: the play
        # still goes through the log, so practice can be saved as a replay.
        if self._match.canPlay(0, card, x, y):
            self.log.add(Command(self._match.tick() + 1, 0, card, x, y))

    def name(self, seat):
        return "You" if seat == 0 else "Training Bot"

    def replay(self):
        """The practice match as a replay, playable in the viewer."""
        return Replay(self._seed, self._deck, Deck.starter(), self.log).encode()


class ReplayDriver(Driver):
    """A finished match, re-simulated from its seed, decks and plays. Nothing
    was recorded frame by frame: the rules are deterministic, so running them
    again on any device draws exactly the match that was played.

    Seeking backwards starts over from tick 0 and runs to the target without
    drawing, which takes milliseconds for a whole match."""

    def __init__(self, replay, name0, name1, bottomSeat):
        super().__init__()
        self._replay = replay
        self._names = [name0, name1]
        self._speed = 100
        self._paused = False
        self._length = -1
        self._me = bottomSeat
        self.log.addAll(replay.commands())
        self._match = replay.start()

    def canStep(self):
        return not self._paused and not self._match.isOver()

    def interactive(self):
        return False

    def speedPercent(self):
        return self._speed

    def setSpeedPercent(self, percent):
        self._speed = max(25, min(800, percent))

    def isPaused(self):
        return self._paused

    def setPaused(self, paused):
        self._paused = paused

    def length(self):
        """How many ticks the match lasted, worked out once by running it."""
        if self._length < 0:
            probe = self._replay.start()
            probe.runToEnd(self.log)
            self._length = probe.tick()
        return self._length

    def seek(self, tick):
        """Jumps to ``tick``, re-simulating from the start when it is behind
        us."""
        if tick < self._match.tick():
            self._match = self._replay.start()
        while self._match.tick() < tick and not self._match.isOver():
            self._match.step(self.log)

    def name(self, seat):
        return self._names[seat]


def _split(s, sep):
    if s is None or len(s) == 0:
        return []
    return s.split(sep)


class OnlineDriver(Driver):
    """Lockstep with the server.

    The server owns the clock. Every couple of ticks it says how far a client
    may simulate (``t``) and which plays it accepted since last time, each
    stamped for a tick a little in the future. The client runs the same rules
    up to ``t`` and never further, so both sides see every play land on the
    same tick. Every ``GameProtocol.HASH_EVERY`` ticks the client sends a hash
    of its state; a client that differs gets the whole log again and
    re-simulates.

    A spectator -- an admin in the console -- is the same thing with no
    seat."""

    def __init__(self, link, start, spectator):
        super().__init__()
        self._link = link
        self._spectator = spectator
        self._listener = None
        self._matchId = None
        self._names = ["", ""]
        self._allowed = 0
        self._restart(start)

    def setListener(self, listener):
        """``listener`` has emote(seat, id),
        ended(result, crowns0, crowns1, trophies, coins, matchId) and
        lost()."""
        self._listener = listener

    def matchId(self):
        return self._matchId

    def _restart(self, m):
        """A ``start`` message: the first one, or the server's answer to a
        hash that did not match. Either way the match is rebuilt from its
        log."""
        self._matchId = gamelink.text(m, "match")
        self._me = 0 if self._spectator else gamelink.number(m, "you")
        self._names = [gamelink.text(m, "name0"), gamelink.text(m, "name1")]
        self._match = Match(Long.parseLong(gamelink.text(m, "seed")),
                           _split(gamelink.text(m, "deck0"), ","), _split(gamelink.text(m, "deck1"), ","))
        self.log.clear()
        self._append(gamelink.text(m, "log"))
        self._allowed = gamelink.number(m, "tick")
        # Catch up at once to where the server already is.
        while self._match.tick() < self._allowed and not self._match.isOver():
            self._match.step(self.log)

    def message(self, m):
        """Everything the server sends during a match comes through here."""
        kind = gamelink.text(m, "type")
        listener = self._listener
        if kind == GameProtocol.TICKS:
            self._append(gamelink.text(m, "c"))
            self._allowed = max(self._allowed, gamelink.number(m, "t"))
        elif kind == GameProtocol.START:
            self._restart(m)
        elif listener is None:
            return
        elif kind == GameProtocol.EMOTE:
            listener.emote(gamelink.number(m, "player"), gamelink.text(m, "id"))
        elif kind == GameProtocol.END:
            listener.ended(gamelink.number(m, "result"), gamelink.number(m, "crowns0"),
                           gamelink.number(m, "crowns1"), gamelink.number(m, "trophies"),
                           gamelink.number(m, "coins"), gamelink.text(m, "match"))
        elif kind == GameProtocol.KICKED:
            listener.lost()

    def canStep(self):
        return self._match.tick() < self._allowed and not self._match.isOver()

    def step(self):
        Driver.step(self)
        if not self._spectator and self._match.tick() % GameProtocol.HASH_EVERY == 0:
            self._link.send('{"type":"sync","t":' + str(self._match.tick()) + ',"h":"'
                            + Match.hex(self._match.stateHash()) + '"}')

    def play(self, card, x, y):
        """Only asks. The play appears when the server stamps it and sends it
        back -- to both players at once."""
        if not self._spectator and self._match.canPlay(self._me, card, x, y):
            self._link.send('{"type":"play","card":"' + card + '","x":' + str(x) + ',"y":' + str(y) + '}')

    def interactive(self):
        return not self._spectator

    def emote(self, id):
        self._link.send('{"type":"emote","id":"' + id + '"}')

    def leave(self):
        self._link.send('{"type":"leave"}')

    def name(self, seat):
        if not self._spectator and seat == self._me:
            return "You"
        return self._names[seat]

    def dispose(self):
        self._link.close()

    def _append(self, encoded):
        for c in _split(encoded, ";"):
            if len(c) > 0:
                self.log.add(Command.decode(c))


class MissionDriver(Driver):
    """A Forge mission: the match its pack describes, its scripted waves and
    its bot, and its story told in speech bubbles that can stop the clock.

    ``MissionRun`` is the whole simulation, the class the server replays a
    result with, so a mission played here and checked there is the same
    match."""

    def __init__(self, pack, missionId, seed, ownDeck):
        super().__init__()
        self._pack = pack
        self._run = MissionRun(pack, missionId, seed, ownDeck)
        self._match = self._run.match()
        self._me = 0
        # Stable: two lines on one tick are said in the order they were
        # written.
        self._dialog = sorted(self._run.mission().dialog, key=lambda s: s.tick)
        self._next = 0
        self._holding = None
        self._listener = None

    def setListener(self, listener):
        """``listener`` has say(step)."""
        self._listener = listener

    def pack(self):
        return self._pack

    def mission(self):
        return self._run.mission()

    def run(self):
        return self._run

    def canStep(self):
        if self._match.isOver() or self._holding is not None:
            return False
        while self._next < len(self._dialog) and self._dialog[self._next].tick <= self._match.tick():
            s = self._dialog[self._next]
            self._next += 1
            if s.freeze:
                self._holding = s
            if self._listener is not None:
                self._listener.say(s)
            if self._holding is not None:
                return False
        return True

    def resume(self):
        """The player has read the line that stopped the clock."""
        self._holding = None

    def step(self):
        self._run.step()

    def play(self, card, x, y):
        if self._holding is None and self._match.canPlay(0, card, x, y):
            self._run.play(Command(self._match.tick() + 1, 0, card, x, y))

    def name(self, seat):
        return "You" if seat == 0 else self._run.mission().name


TROOP = "squire"
RANGED = "twin-archers"
SPELL = "fire-orb"


def _inHand(m, card):
    for i in range(Deck.HAND):
        if card == m.player(0).hand(i):
            return True
    return False


def _openingSeed():
    """The first seed whose opening hand has every card the lesson needs."""
    for s in range(1, 10000):
        m = Match(s, Deck.starter(), Deck.starter())
        if _inHand(m, TROOP) and _inHand(m, RANGED) and _inHand(m, SPELL):
            return s
    return 1


class TutorialDriver(Driver):
    """The training battle: an ordinary match against the bot, except that
    the lesson can hold time still while it explains, and the opponent only
    moves when the lesson says so until the player is let loose.

    The seed is chosen so that the opening hand holds the three cards the
    lesson teaches with; the rules are the real ones."""

    TROOP = TROOP
    RANGED = RANGED
    SPELL = SPELL

    def __init__(self):
        super().__init__()
        self._me = 0
        self._seed = _openingSeed()
        self._match = Match(self._seed, Deck.starter(), Deck.starter())
        self._bot = None
        self._paused = True

    def setPaused(self, paused):
        self._paused = paused

    def isPaused(self):
        return self._paused

    def unleash(self):
        """The lesson is over: from here the opponent plays, slowly."""
        self._paused = False
        if self._bot is None:
            self._bot = Bot(1, self._seed, 90)

    def enemyAttack(self):
        """The opponent sends a troop down the left lane, so the lesson has
        something to defend against."""
        x = Arena.CLASSIC.laneX(0)
        y = Arena.CLASSIC.mirrorY(21 * Arena.TILE)
        for i in range(Deck.HAND):
            card = self._match.player(1).hand(i)
            d = Cards.get(card)
            if d is not None and d.kind == CardDef.TROOP and not d.isFlying() and self._match.canPlay(1, card, x, y):
                self.log.add(Command(self._match.tick() + 1, 1, card, x, y))
                return

    def canStep(self):
        return not self._paused and not self._match.isOver()

    def step(self):
        if self._bot is not None:
            c = self._bot.decide(self._match, 1)
            if c is not None:
                self.log.add(c)
        Driver.step(self)

    def play(self, card, x, y):
        if self._match.canPlay(0, card, x, y):
            self.log.add(Command(self._match.tick() + 1, 0, card, x, y))

    def name(self, seat):
        return "You" if seat == 0 else "Training Dummy"
