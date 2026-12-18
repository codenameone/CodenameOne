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
"""``RaceRoom``: one race in progress. The server runs the same ``Run`` every
client runs: a player's input is stamped ``INPUT_DELAY`` ticks ahead, so it
reaches every client before that tick is simulated, and the room's log is
the whole race. Nothing here is thread safe; ``rooms`` holds the lock.
"""
from dash import rules
from dash.game import protocol

# Inputs one seat may send in FLOOD_WINDOW ticks. A thumb manages about
# eight a second; a script manages sixty.
FLOOD_LIMIT = 16
FLOOD_WINDOW = rules.TICKS_PER_SECOND


class RaceRoom:
    def __init__(self, id, level, definition, catalog, seed, seats, started_at):
        self.id = id
        self.level = level
        self.seats = seats
        self.match = rules.Match(definition, catalog, seed, seats, lambda i: seats[i].is_bot())
        # When tick 0 runs: the end of the countdown.
        self.started_at = started_at
        self.spectators = []
        # Every input in stamp order, as (tick, seat, bits); what TICKS
        # sends.
        self.log = []
        self._pending = {}
        # The server's hash every HASH_EVERY ticks, for SYNC.
        self.hashes = {}
        self.sent = 0
        self.last_sent_tick = 0

    def tick(self):
        return self.match.tick()

    def seat_of(self, username):
        for i in range(len(self.seats)):
            if self.seats[i].username == username:
                return i
        return -1

    def intent(self, seat, bits):
        """A player's input. Answers False when it is dropped: a flood, a
        runner that is out, or a race that is over. One sent during the
        countdown is kept, stamped for tick INPUT_DELAY."""
        if seat < 0 or self.match.over() or not self.match.running(seat):
            return False
        s = self.seats[seat]
        now = self.match.tick()
        in_window = 0
        for i in range(s.recent_count):
            if now - s.recent[i] < FLOOD_WINDOW:
                in_window += 1
        if in_window >= FLOOD_LIMIT:
            s.floods += 1
            return False
        s.recent[s.recent_count % len(s.recent)] = now
        s.recent_count = s.recent_count + 1 if s.recent_count < len(s.recent) else s.recent_count
        at = now + protocol.INPUT_DELAY
        clean = bits & rules.INPUT_ALL
        if clean == 0:
            return False
        row = self._pending.get(at)
        if row is None:
            row = [0] * len(self.seats)
            self._pending[at] = row
        row[seat] |= clean
        self.log.append((at, seat, clean))
        return True

    def step(self):
        now = self.match.tick()
        row = self._pending.pop(now, None)
        if row is None:
            row = [0] * len(self.seats)
        for i in range(len(self.seats)):
            if self.match.bots[i] is not None:
                b = self.match.decide(i)
                if b != 0:
                    row[i] |= b
                    self.log.append((now, i, b))
            if row[i] != 0:
                self.match.record(now, i, row[i])
        self.match.step(row)
        t = self.match.tick()
        if t % protocol.HASH_EVERY == 0:
            self.hashes[t] = self.match.state_hash()
            self.hashes.pop(t - protocol.HASH_EVERY * 20, None)

    def is_over(self):
        """Over when the rules say so, or when no player is still running:
        bots racing each other is not worth simulating."""
        if self.match.over():
            return True
        for i in range(len(self.seats)):
            if not self.seats[i].is_bot() and not self.seats[i].left and self.match.running(i):
                return False
        return True

    def places(self):
        """Each seat's place, 0 first: runners who finished by when they
        did, then everyone else by score."""
        n = len(self.seats)
        order = [0] * n
        for i in range(n):
            # Insertion sort, as the Java room does: six runners at most.
            j = i
            while j > 0 and self._ahead(i, order[j - 1]):
                order[j] = order[j - 1]
                j -= 1
            order[j] = i
        place = [0] * n
        for p in range(n):
            place[order[p]] = p
        return place

    def _ahead(self, a, b):
        m = self.match
        if m.finished(a) != m.finished(b):
            return m.finished(a)
        if m.finished(a) and m.end_tick(a) != m.end_tick(b):
            return m.end_tick(a) < m.end_tick(b)
        return m.score(a) > m.score(b)

    def humans(self):
        return sum(1 for s in self.seats if not s.is_bot())

    def leader(self):
        """The seat in front right now, for the live list."""
        best = 0
        for i in range(1, len(self.seats)):
            if self.match.z(i) > self.match.z(best):
                best = i
        return best
