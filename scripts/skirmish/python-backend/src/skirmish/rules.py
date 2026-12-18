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

A mission result is a replay the server plays again with its own bot, a
match room runs the very simulation both players' apps run, and a pack is
parsed, checked and hashed by the same code the editor runs, so the server
must run exactly what the app ran: the ``shared`` module's ``rules`` and
``rules.forge`` packages. They are Java, imported the Codename One way
under ``java.``; this module is the only one that does, and it hands the
rest of the server plain Python values. Java's public fields are read and
written only in here.

Under CPython the same imports work through scripts/python-backend/
javabridge.py, which the tests install.
"""
from java.java.util import ArrayList
from java.com.codenameone.examples.skirmish.api import GameProtocol  # noqa: F401  (protocol.py reads it)
from java.com.codenameone.examples.skirmish.rules import (Bot, CardDef, Cards, Command, Deck, Match as JMatch, Replay,
                                                      RulesVersion)
from java.com.codenameone.examples.skirmish.rules.forge import (AssetRef, ContentPack, ContentRef, GlbInspector,
                                                            Json, MissionRun, PackCodec, Samples, Validator)

OFFICIAL_ID = str(Samples.OFFICIAL_ID)
MAX_CHARS = int(Json.MAX_CHARS)
MAX_MISSIONS = int(Validator.MAX_MISSIONS)
MAX_IMAGE_BYTES = int(Validator.MAX_IMAGE_BYTES)
RULES_VERSION = str(RulesVersion.ID)
IMAGE = str(AssetRef.IMAGE)
MODEL = str(AssetRef.MODEL)
TICKS_PER_SECOND = int(JMatch.TICKS_PER_SECOND)
DECK_SIZE = int(Deck.SIZE)
HAND = int(Deck.HAND)
DRAW = int(JMatch.DRAW)


def _message(err):
    """The reason a Java exception carries, as the Java server's handler
    prints it."""
    m = err.getMessage()
    return "" if m is None else str(m)


def wrap(value):
    """A Java ``long``: a seed is signed 64 bits."""
    return (value + (1 << 63)) % (1 << 64) - (1 << 63)


def starter_deck():
    return [str(c) for c in Deck.starter()]


def is_valid_deck(deck):
    return bool(Cards.isValidDeck(deck))


def card_cost(card_id):
    """A built-in card's elixir cost, None for an unknown id."""
    c = Cards.get(card_id)
    return None if c is None else int(c.cost)


def card_kind(card_id):
    c = Cards.get(card_id)
    return None if c is None else int(c.kind)


def is_spell(card_id):
    c = Cards.get(card_id)
    return c is not None and int(c.kind) == int(CardDef.SPELL)


def hex_hash(h):
    return str(JMatch.hex(h))


def is_slug(text, low, high):
    return bool(Validator.isSlug(text, low, high))


def new_log():
    """An empty command log: a Java list, because the match steps against
    the very list the room appends to."""
    return ArrayList()


def _commands(commands):
    if isinstance(commands, (list, tuple)):
        out = ArrayList()
        for c in commands:
            out.add(c)
        return out
    return commands


def command(tick, player, card_id, x, y):
    return Command(tick, player, card_id, x, y)


def encode_command(c):
    return str(c.encode())


def encode_replay(seed, deck0, deck1, commands):
    return str(Replay(seed, deck0, deck1, _commands(commands)).encode())


class Match:
    """A match: the shared ``Match`` every client runs too. Everything it
    answers is a plain Python value."""

    def __init__(self, seed, deck0, deck1):
        self.java = JMatch(seed, deck0, deck1)
        self.seed = seed

    def tick(self):
        return int(self.java.tick())

    def over(self):
        return bool(self.java.isOver())

    def result(self):
        return int(self.java.result())

    def crowns(self, p):
        return int(self.java.player(p).crowns())

    def hand(self, p):
        ps = self.java.player(p)
        return [str(ps.hand(i)) for i in range(HAND)]

    def can_play(self, p, card_id, x, y):
        return bool(self.java.canPlay(p, card_id, x, y))

    def step(self, commands):
        self.java.step(_commands(commands))

    def state_hash(self):
        return int(self.java.stateHash())


class Decider:
    """The training bot of a seat: ``Bot.decide`` at a tick, a ``Command``
    or None."""

    def __init__(self, player, seed):
        self.java = Bot(player, seed)

    def decide(self, match, delay):
        return self.java.decide(match.java, delay)


class Mission:
    def __init__(self, java):
        self.java = java
        self.id = str(java.id)
        self.name = str(java.name)
        self.reward_coins = int(java.rewardCoins)
        self.reward_xp = int(java.rewardXp)

    def stars(self, played):
        return int(self.java.stars(played.java))


class Pack:
    """A ``ContentPack``, read once into Python values; the Java object
    stays inside for what the rules do with it."""

    def __init__(self, java):
        self.java = java
        self.id = str(java.id)
        self.name = str(java.name)
        self.author = str(java.author)
        self.description = str(java.description)
        self.missions = int(java.missions.size())
        self.cards = int(java.cards.size())
        self.assets = [(str(a.sha256), str(a.name)) for a in java.assets]

    def hash(self):
        return str(self.java.hash())

    def canonical(self):
        return str(PackCodec.write(self.java))

    def mission(self, mission_id):
        found = self.java.mission(mission_id)
        return None if found is None else Mission(found)

    def with_author(self, author):
        """The pack with its byline set: the player's battle name, never
        what the file says."""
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
    """A replay, decoded."""

    def __init__(self, java):
        self.java = java
        self.content = str(java.content())

    def ref(self):
        """``ContentRef.parse`` of what the replay names: ``(pack, hash,
        mission)``; None when it names nothing. ValueError when it is not
        a reference."""
        if len(self.content) == 0:
            return None
        try:
            r = ContentRef.parse(self.content)
        except Exception as err:
            raise ValueError(_message(err))
        return str(r.pack), str(r.hash), None if r.mission is None else str(r.mission)


def decode_replay(text):
    try:
        return Rerun(Replay.decode(text))
    except Exception as err:
        raise ValueError(_message(err))


class Played:
    """A verified mission: the server's own play of a replay."""

    def __init__(self, match):
        self.java = match


def verify(pack, mission_id, replay):
    """``MissionRun.verify``: ValueError with its reason when the replay
    does not hold."""
    try:
        return Played(MissionRun.verify(pack.java, mission_id, replay.java))
    except Exception as err:
        raise ValueError(_message(err))
