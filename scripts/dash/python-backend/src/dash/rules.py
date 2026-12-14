# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""The game's rules, from the Java the app and this server share.

A level result is a replay the server plays again with its own bot, and a
pack is parsed, checked and hashed by the same code the editor runs, so the
server must run the very simulation the app ran: the ``shared`` module's
``rules`` and ``rules.forge`` packages. They are Java, imported the
Codename One way under ``java.``; this module is the only one that does,
and it hands the rest of the server plain Python values. Java's public
fields are read and written only in here.

Under CPython the same imports work through scripts/python-backend/
javabridge.py, which the tests install.
"""
from java.com.codenameone.examples.dash.api import GameProtocol
from java.com.codenameone.examples.dash.rules import (Bot, CityRoute, Content, Input, Json, Recorder, Replay,
                                                      RulesVersion, Run)
from java.com.codenameone.examples.dash.rules.forge import (AssetRef, ContentPack, ContentRef, GlbInspector,
                                                            LevelRun, PackCodec, Samples, Validator)

CAUSEWAY = str(Content.CAUSEWAY)
ENDLESS = str(Content.ENDLESS)
TUTORIAL = str(Content.TUTORIAL)
OFFICIAL_ID = str(Samples.OFFICIAL_ID)
CITY_PREFIX = str(CityRoute.ID_PREFIX)
MAX_CHARS = int(Json.MAX_CHARS)
MAX_LEVELS = int(Validator.MAX_LEVELS)
MAX_IMAGE_BYTES = int(Validator.MAX_IMAGE_BYTES)
RULES_VERSION = str(RulesVersion.ID)
IMAGE = str(AssetRef.IMAGE)
MODEL = str(AssetRef.MODEL)
INPUT_ALL = int(Input.ALL)
INPUT_LEFT = int(Input.LEFT)
INPUT_JUMP = int(Input.JUMP)
TICKS_PER_SECOND = int(Run.TICKS_PER_SECOND)


def _message(err):
    """The reason a Java exception carries, as the Java server's handler
    prints it."""
    m = err.getMessage()
    return "" if m is None else str(m)


def wrap(value):
    """A Java ``long``: arithmetic on seeds wraps at 64 bits."""
    return (value + (1 << 63)) % (1 << 64) - (1 << 63)


def has_level(ref):
    """Whether ``ref`` names one of the game's own levels."""
    return Content.level(ref) is not None


def game_level(ref):
    """One of the game's own levels, or None."""
    found = Content.level(ref)
    return None if found is None else Level(found)


def game_catalog():
    return Content.catalog()


def level_ids():
    return [str(level.id) for level in Content.levels()]


def game_levels():
    return [Level(level) for level in Content.levels()]


def play_bot(level, seed, skill, salt):
    """The rules' own bot's run of a game level on ``seed``, recorded:
    ``(replay, played)`` as a player's own submission would be."""
    rec = Recorder(Run(level.java, Content.catalog(), seed, 1))
    bot = Bot(wrap(seed * 31 + salt), skill)
    while not rec.run().over():
        rec.step([int(bot.decide(rec.run(), 0))])
    return Rerun(rec.replay()), Played(rec.run())


class Race:
    """A race of several bots: how each finished, and the recorded replay."""

    def __init__(self, places, points, ticks, replay):
        self.places = places
        self.points = points
        self.ticks = ticks
        self.replay = replay


def play_race(level, seed, skills):
    """The rules' own bots racing each other on ``seed``, one per entry of
    ``skills``; each one's place counts the runners ahead of it."""
    n = len(skills)
    run = Run(level.java, Content.catalog(), seed, n)
    rec = Recorder(run, level.java.id)
    bots = [Bot(wrap(seed * 31 + i), skills[i]) for i in range(n)]
    while not run.over():
        rec.step([int(bots[i].decide(run, i)) for i in range(n)])
    z = [int(run.runner(i).z) for i in range(n)]
    sc = [int(run.runner(i).score()) for i in range(n)]

    def ahead(a, b):
        if z[a] != z[b]:
            return z[a] > z[b]
        return sc[a] > sc[b] if sc[a] != sc[b] else a < b

    places = [sum(1 for j in range(n) if j != i and ahead(j, i)) for i in range(n)]
    return Race(places, sc, int(run.tick()), str(rec.replay().encode()))


def daily_seed(day):
    return int(Content.dailySeed(day))


def weekly_seed(week, level):
    return int(Content.weeklySeed(week, level))


def is_slug(text, low, high):
    return bool(Validator.isSlug(text, low, high))


class Level:
    def __init__(self, java):
        self.java = java
        self.id = str(java.id)
        self.name = str(java.name)


class Pack:
    """A ``ContentPack``, read once into Python values; the Java object
    stays inside for what the rules do with it."""

    def __init__(self, java):
        self.java = java
        self.id = str(java.id)
        self.name = str(java.name)
        self.author = str(java.author)
        self.description = str(java.description)
        self.levels = int(java.levels.size())
        self.defs = int(java.defs.size())
        self.assets = [(str(a.sha256), str(a.name)) for a in java.assets]

    def hash(self):
        return str(self.java.hash())

    def catalog(self):
        """The pack's own catalog of obstacles and pickups, as the rules
        take it."""
        return self.java.catalog()

    def canonical(self):
        return str(PackCodec.write(self.java))

    def level(self, level_id):
        found = self.java.level(level_id)
        return None if found is None else Level(found)

    def with_author(self, author):
        """The pack with its byline set: the player's race name, never what
        the file says."""
        self.java.author = author
        return Pack(self.java)

    def with_version(self, version):
        self.java.version = version
        return self

    def forked(self, new_id):
        """A copy as a fresh, unpublished draft under ``new_id``."""
        self.java.id = new_id
        self.java.version = 0
        return Pack(self.java)


def parse(content):
    """A pack from its JSON; ValueError with the reason when it is not
    one."""
    try:
        return Pack(PackCodec.read(content))
    except Exception as err:
        raise ValueError(_message(err))


def official():
    return Pack(Samples.official())


def hash_of(canonical):
    """``ContentPack.hashOf``: the hash a pack's canonical text is known by."""
    return str(ContentPack.hashOf(canonical))


def problems(pack):
    """What stops a pack being published: ``Validator.check``."""
    return [str(p) for p in Validator.check(pack.java)]


def inspect_model(data):
    """A model file's check: ``(problem, animations)``, problem None when
    it can be used."""
    report = GlbInspector.inspect(data)
    if report.ok():
        return None, [str(a) for a in report.animations]
    return str(report.problem), []


class Rerun:
    """A replay of a run, decoded."""

    def __init__(self, java):
        self.java = java
        self.level_id = str(java.levelId())
        self.seed = int(java.seed())

    def encode(self):
        return str(self.java.encode())

    def events(self):
        """Every input as ``[tick, runner, bits]``."""
        return [[int(e) for e in self.java.event(i)] for i in range(int(self.java.eventCount()))]

    def scores(self, level):
        """Each runner's score when the replay is played again on ``level``
        (a ``Level``) with the game's own catalog."""
        run = self.java.play(level.java, Content.catalog())
        return [int(run.runner(i).score()) for i in range(int(run.runnerCount()))]


def decode_replay(text):
    try:
        return Rerun(Replay.decode(text))
    except Exception as err:
        raise ValueError(_message(err))


class Played:
    """A verified run: the server's own play of a replay."""

    def __init__(self, run):
        self.java = run
        self.stars = int(run.stars(0))
        runner = run.runner(0)
        self.score = int(runner.score())
        self.distance = int(runner.z) // 1000
        self.coins = int(runner.coins)
        self.content_hash = int(run.level().contentHash())


def verify(pack, level_id, replay):
    """``LevelRun.verify``: ValueError with its reason when the replay does
    not hold."""
    try:
        return Played(LevelRun.verify(pack.java, level_id, replay.java))
    except Exception as err:
        raise ValueError(_message(err))


def replay_level_id(pack, level_id):
    return str(LevelRun.replayLevelId(pack.java, level_id))


def parse_ref(level_id):
    """``ContentRef.parse``: ``(pack, hash, level)``; ValueError when it is
    not one."""
    try:
        r = ContentRef.parse(level_id)
        return str(r.pack), str(r.hash), str(r.level)
    except Exception as err:
        raise ValueError(_message(err))


class City:
    """A route a city run carries, and the level the server builds from it
    rather than trusting anything else about it."""

    def __init__(self, route):
        self.level = route.level()
        self.level_id = str(self.level.id)
        self.name = str(self.level.name)


def decode_city(spec):
    try:
        return City(CityRoute.decode(spec))
    except Exception as err:
        raise ValueError(_message(err))


def verify_city(city, replay):
    try:
        return Played(LevelRun.verify(city.level, Content.catalog(), replay.java))
    except Exception as err:
        raise ValueError(_message(err))


class Match:
    """The race a room runs: the shared ``Run`` every client runs too, the
    ``Replay`` that records it, and the server's bots, each seeded from the
    race so a replay of the room makes the same choices. Everything it
    answers is a plain Python value."""

    def __init__(self, level, catalog, seed, seats, is_bot):
        n = len(seats)
        self.run = Run(level.java, catalog, seed, n)
        self.replay = Replay(level.java.id, level.java.contentHash(), seed, n)
        self.seed = seed
        self.bots = [Bot(wrap(seed + 977 * i), 55 + 12 * (i % 4)) if is_bot(i) else None for i in range(n)]

    def tick(self):
        return int(self.run.tick())

    def over(self):
        return bool(self.run.over())

    def running(self, seat):
        return bool(self.run.runner(seat).running())

    def decide(self, seat):
        """What the seat's bot does this tick; 0 for none."""
        return int(self.bots[seat].decide(self.run, seat))

    def record(self, tick, seat, bits):
        self.replay.record(tick, seat, bits)

    def step(self, row):
        self.run.step(row)

    def state_hash(self):
        return int(self.run.stateHash())

    def encode(self):
        return str(self.replay.encode())

    def score(self, seat):
        return int(self.run.runner(seat).score())

    def z(self, seat):
        return int(self.run.runner(seat).z)

    def coins(self, seat):
        return int(self.run.runner(seat).coins)

    def finished(self, seat):
        return bool(self.run.runner(seat).finished)

    def end_tick(self, seat):
        return int(self.run.runner(seat).endTick)
