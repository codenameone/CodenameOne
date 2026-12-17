"""What moves a run forward: the player alone, a live race, or a replay. The
view asks a driver whether it may step, steps it, and hands it the player's
input; it never touches the simulation itself."""
from java.com.codenameone.examples.dash.api import GameProtocol
from java.com.codenameone.examples.dash.rules import Bot, Recorder, Run, Text
from java.java.lang import Long, System
from java.java.util import List as JavaList

from dash.net import gamelink


class Driver:
    def __init__(self):
        self.run = None
        self.me = 0

    def name(self, runner):
        return "You" if runner == self.me else "Runner " + str(runner + 1)

    def canStep(self):
        return False

    def step(self):
        pass

    def input(self, bits):
        pass

    def ghosts(self):
        return []

    def interactive(self):
        return True

    def speedPercent(self):
        return 100

    def countdownTicks(self):
        return 0

    def dispose(self):
        pass


class ReplayFeed:
    """Plays a replay's recorded input into a run, tick by tick."""

    def __init__(self, replay):
        self._replay = replay
        self._runners = replay.runners()
        self._next = 0

    def step(self, run):
        if run.over():
            return
        inputs = [0] * self._runners
        tick = run.tick()
        while self._next < self._replay.eventCount():
            e = self._replay.event(self._next)
            if e[0] > tick:
                break
            if e[0] == tick and 0 <= e[1] < len(inputs):
                inputs[e[1]] |= e[2]
            self._next += 1
        run.step(inputs)


class SoloDriver(Driver):
    """One player, recorded for the server to check, with ghosts or bots
    running beside them on the same seed."""

    def __init__(self, level, seed):
        super().__init__()
        self.run = Run(level.level, level.catalog, seed, 1)
        self._recorder = Recorder(self.run, level.ref)
        self._ghosts = []
        self._feeds = []
        self._bots = []
        self._names = []
        self._pending = 0

    def ghost(self, level, replay, name):
        if (replay is not None and replay.levelHash() == level.level.contentHash()
                and replay.runners() == 1):
            self._ghosts.append(Run(level.level, level.catalog, replay.seed(), 1))
            self._feeds.append(ReplayFeed(replay))
            self._bots.append(None)
            self._names.append(name)
        return self

    def bot(self, level, skill, name):
        self._ghosts.append(Run(level.level, level.catalog, self.run.seed(), 1))
        self._feeds.append(None)
        self._bots.append(Bot(self.run.seed() + 977 * (len(self._bots) + 1), skill))
        self._names.append(name)
        return self

    def canStep(self):
        return not self.run.over()

    def step(self):
        inputs = [self._pending]
        self._pending = 0
        self._recorder.step(inputs)
        for i, g in enumerate(self._ghosts):
            if g.over():
                continue
            b = self._bots[i]
            if b is not None:
                g.step([b.decide(g, 0)])
            else:
                self._feeds[i].step(g)

    def input(self, bits):
        if not self.run.over():
            self._pending |= bits

    def ghosts(self):
        return list(self._ghosts)

    def ghostName(self, i):
        return self._names[i]

    def replay(self):
        return self._recorder.replay()


class ReplayDriver(Driver):
    """A recorded race played back: paused, sped up, scrubbed, following any
    runner."""

    def __init__(self, level, replay, names, follow):
        super().__init__()
        self._level = level
        self._replay = replay
        self._names = [] if names is None else list(names)
        self._speed = 100
        self._paused = False
        self._feed = None
        self.me = max(0, min(follow, replay.runners() - 1))
        self._restart()
        while not self.run.over():
            self._feed.step(self.run)
        self._length = self.run.tick()
        self._restart()

    def length(self):
        return self._length

    def _restart(self):
        self.run = Run(self._level.level, self._level.catalog, self._replay.seed(), self._replay.runners())
        self._feed = ReplayFeed(self._replay)

    def canStep(self):
        return not self._paused and not self.run.over()

    def step(self):
        self._feed.step(self.run)

    def interactive(self):
        return False

    def speedPercent(self):
        return self._speed

    def setSpeedPercent(self, percent):
        self._speed = max(25, min(800, percent))

    def setPaused(self, p):
        self._paused = p

    def isPaused(self):
        return self._paused

    def seek(self, tick):
        if tick < self.run.tick():
            self._restart()
        while self.run.tick() < tick and not self.run.over():
            self._feed.step(self.run)

    def follow(self, runner):
        self.me = max(0, min(runner, self.run.runnerCount() - 1))

    def name(self, runner):
        if runner < len(self._names) and self._names[runner]:
            return self._names[runner]
        return Driver.name(self, runner)


class RaceDriver(Driver):
    """A live race. The server is the clock: it sends everyone's input in
    batches and the tick it is safe to run to, and every client runs the same
    simulation from it. The driver sends this player's input and, now and
    then, a hash of its state, so a client that drifted is caught."""

    def __init__(self, link, level, start, spectator):
        super().__init__()
        self._link = link
        self._level = level
        self._spectator = spectator
        self._listener = None
        self._raceId = None
        self._names = []
        self._allowed = 0
        self._startsAt = 0
        self._log = []
        self._next = 0
        self._runners = 1
        self._lastSent = -1
        self._sentThisTick = 0
        self._restart(start)

    def setListener(self, listener):
        """``listener`` has emote(from, id), chat(from, text),
        ended(places, scores, trophies, coins, raceId) and lost()."""
        self._listener = listener

    def raceId(self):
        return self._raceId

    def _restart(self, m):
        self._raceId = gamelink.text(m, "race")
        self.me = 0 if self._spectator else gamelink.number(m, "you")
        self._names = strings(m.get("names"))
        self._runners = max(1, len(self._names))
        self.run = Run(self._level.level, self._level.catalog, int(gamelink.text(m, "seed")), self._runners)
        self._log = []
        self._next = 0
        self._append(gamelink.text(m, "log"))
        self._allowed = gamelink.number(m, "tick")
        self._startsAt = System.currentTimeMillis() + gamelink.number(m, "startIn")
        while self.run.tick() < self._allowed and not self.run.over():
            self._stepRun()

    def message(self, m):
        kind = gamelink.text(m, "type")
        listener = self._listener
        if kind == GameProtocol.TICKS:
            self._append(gamelink.text(m, "i"))
            self._allowed = max(self._allowed, gamelink.number(m, "t"))
        elif kind == GameProtocol.START:
            self._restart(m)
        elif listener is None:
            return
        elif kind == GameProtocol.EMOTE:
            listener.emote(gamelink.text(m, "from"), gamelink.text(m, "id"))
        elif kind == GameProtocol.CHAT:
            listener.chat(gamelink.text(m, "from"), gamelink.text(m, "text"))
        elif kind == GameProtocol.END:
            listener.ended(ints(gamelink.text(m, "places")), ints(gamelink.text(m, "scores")),
                           gamelink.number(m, "trophies"), gamelink.number(m, "coins"), gamelink.text(m, "race"))
        elif kind == GameProtocol.KICKED:
            listener.lost()

    def canStep(self):
        return self.run.tick() < self._allowed and not self.run.over()

    def step(self):
        self._stepRun()
        if not self._spectator and self.run.tick() % GameProtocol.HASH_EVERY == 0:
            self._link.send('{"type":"' + GameProtocol.SYNC + '","t":' + str(self.run.tick()) + ',"h":"'
                            + Long.toHexString(self.run.stateHash()) + '"}')

    def _stepRun(self):
        inputs = [0] * self._runners
        tick = self.run.tick()
        log = self._log
        while self._next < len(log) and log[self._next][0] <= tick:
            t, seat, bits = log[self._next]
            if t == tick and 0 <= seat < len(inputs):
                inputs[seat] |= bits
            self._next += 1
        self.run.step(inputs)

    def input(self, bits):
        if self._spectator or bits == 0 or self.run.over():
            return
        tick = self.run.tick()
        if self._lastSent == tick and (self._sentThisTick & bits) == bits:
            return
        if self._lastSent != tick:
            self._sentThisTick = 0
        self._lastSent = tick
        self._sentThisTick |= bits
        self._link.send('{"type":"' + GameProtocol.INPUT + '","b":' + str(bits) + '}')

    def interactive(self):
        return not self._spectator

    def countdownTicks(self):
        left = self._startsAt - System.currentTimeMillis()
        return 0 if left <= 0 else left * Run.TICKS_PER_SECOND // 1000

    def emote(self, id):
        self._link.send('{"type":"' + GameProtocol.EMOTE + '","id":"' + id + '"}')

    def leave(self):
        self._link.send('{"type":"' + GameProtocol.LEAVE + '"}')

    def link(self):
        return self._link

    def name(self, runner):
        if not self._spectator and runner == self.me:
            return "You"
        return self._names[runner] if runner < len(self._names) else Driver.name(self, runner)

    def dispose(self):
        self._link.close()

    def _append(self, encoded):
        for item in Text.split(encoded, ";"):
            f = Text.split(item, ",")
            if len(f) != 3:
                continue
            self._log.append((int(f[0]), int(f[1]), int(f[2])))


def ints(csv):
    if not csv:
        return []
    return [0 if not v else int(v) for v in Text.split(csv, ",")]


def strings(value):
    if not isinstance(value, (list, JavaList)):
        return []
    return ["" if v is None else str(v) for v in value]
