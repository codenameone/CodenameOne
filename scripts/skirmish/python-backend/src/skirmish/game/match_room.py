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
"""``MatchRoom``: one match being played: the authoritative match, who is in
it, and the log of every command, which is also the replay.

Nothing here trusts a client. A play is only an intent: the room stamps it
with the tick it will execute on, appends it to the log and sends the log
on. The shared rules then decide, identically on every machine, whether it
was legal. Rooms are driven by ``rooms`` under its lock.
"""
from skirmish import rules
from skirmish.game import protocol
from skirmish.game.seat import Seat  # noqa: F401  (the room's seats)

# Plays a seat may make in FLOOD_WINDOW ticks before the rest are dropped.
FLOOD_LIMIT = 6
FLOOD_WINDOW = 20


class MatchRoom:
    def __init__(self, id, seed, a, b, now):
        self.id = id
        self.seats = [a, b]
        self.match = rules.Match(seed, a.deck, b.deck)
        self.bot = rules.Decider(1, seed ^ 0x1234) if b.is_bot() else None
        self.started_at = now
        self.spectators = []
        # Every command in stamp order, a Java list the match steps against.
        self.log = rules.new_log()
        # Index into the log of the first command not yet sent.
        self.sent = 0
        self.last_sent_tick = -1
        self.forfeit = -1
        self.hashes = {}

    def tick(self):
        return self.match.tick()

    def seat_of(self, username):
        for i in range(2):
            if self.seats[i].username == username:
                return i
        return -1

    def intent(self, player, card, x, y):
        """Accepts a play intent from ``player``. Answers False when it was
        dropped."""
        if self.match.over():
            return False
        seat = self.seats[player]
        now = self.match.tick()
        in_window = 0
        for i in range(seat.recent_count):
            if now - seat.recent[i] < FLOOD_WINDOW:
                in_window += 1
        if in_window >= FLOOD_LIMIT:
            seat.floods += 1
            return False
        seat.recent[seat.recent_count % len(seat.recent)] = now
        seat.recent_count = min(seat.recent_count + 1, len(seat.recent))
        # A cheap early answer; the rules check again when the command
        # executes.
        if not self.match.can_play(player, card, x, y):
            seat.rejected += 1
            return False
        self.log.add(rules.command(now + protocol.INPUT_DELAY, player, card, x, y))
        return True

    def step(self):
        """Advances one tick, letting the bot decide first."""
        if self.bot is not None:
            c = self.bot.decide(self.match, protocol.INPUT_DELAY)
            if c is not None:
                self.log.add(c)
        self.match.step(self.log)
        t = self.match.tick()
        if t % protocol.HASH_EVERY == 0:
            self.hashes[t] = self.match.state_hash()
            self.hashes.pop(t - 10 * protocol.HASH_EVERY, None)

    def result(self):
        """The match's result, or the side that did not leave."""
        return 1 - self.forfeit if self.forfeit >= 0 else self.match.result()

    def is_over(self):
        return self.forfeit >= 0 or self.match.over()

    def replay(self):
        """The room's replay, encoded."""
        return rules.encode_replay(self.match.seed, self.seats[0].deck, self.seats[1].deck, self.log)
