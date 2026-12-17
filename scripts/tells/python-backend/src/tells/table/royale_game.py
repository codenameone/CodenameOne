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
"""``RoyaleGame``: one game -- a battle royale across several tables, or a
private table of friends.

It is a plain state machine over time: ``tick`` deals, lets bots act, folds
people whose clock ran out, busts players and moves them between tables.
Nothing here sends anything; it fills an ``Out`` that the director delivers
once it has let go of its lock. The poker itself -- the hand, the deck, the
bots, the seating and blind rules -- is the template's shared Java
(``com.codenameone.examples.tells.poker``), the same code the app deals its
offline games with.
"""
import json

from java.com.codenameone.examples.tells.poker import (ActionType, Deck, HoldemHand, RoyaleRules, SeededRandom,
                                                       TellRead)
from java.java.util import ArrayList

from tells import rules

TABLE_SIZE = int(RoyaleRules.TABLE_SIZE)


def write(frame):
    """``Json.write``: compact, keys in the order they were put."""
    return json.dumps(frame, separators=(",", ":"))


class Out:
    """What a tick produced: frames for people, and finished players."""

    def __init__(self):
        self.frames = []
        self.finished = []
        self.over = False

    def send(self, username, frame):
        self.frames.append((username, write(frame)))


class Finish:
    """A player who is out of a game, and how they did."""

    def __init__(self, who, place, kind, field, seconds):
        self.who = who
        self.place = place
        self.kind = kind
        self.field = field
        self.seconds = seconds


class Table:
    def __init__(self, index):
        self.index = index
        self.seats = [None] * TABLE_SIZE
        self.hand = None
        self.button = 0
        self.hand_number = 0
        # When the clock runs out for the seat to act, or when the next hand
        # is dealt while between hands.
        self.deadline = 0
        # Events of the current hand already sent.
        self.sent_events = 0

    def count(self):
        return sum(1 for s in self.seats if s is not None)

    def in_hand(self):
        return self.hand is not None and not self.hand.isComplete()


def _action(name):
    """``ActionType.valueOf``, answering None for a name that is not one."""
    if not isinstance(name, str):
        return None
    for a in ActionType.values():
        if str(a.name()) == name:
            return a
    return None


def _message(e):
    """A Java exception's message, under JPype and natively."""
    get = getattr(e, "getMessage", None)
    if get is not None:
        try:
            return str(get())
        except Exception:
            pass
    return str(e.args[0]) if e.args else str(e)


class RoyaleGame:
    def __init__(self, gid, kind, players, timing, seed, now):
        self.id = gid
        # "ROYALE" or "PRIVATE".
        self.kind = kind
        self.players = list(players)
        self.field = len(players)
        self.timing = timing
        self.random = SeededRandom(seed)
        self.started_at = now
        self.left = len(players)
        self.hands_dealt = 0
        self.tables = []
        ids = ArrayList()
        for s in players:
            ids.add(s.id)
        seating = RoyaleRules.seat(ids)
        for t in range(seating.size()):
            table = Table(t)
            self.tables.append(table)
            for pid in seating.get(t):
                self._sit(self.by_id(str(pid)), table)
            table.deadline = now + timing.first_hand_millis

    def by_id(self, pid):
        for s in self.players:
            if s.id == pid:
                return s
        return None

    def players_left(self):
        return self.left

    def people(self):
        return [s for s in self.players if not s.is_bot()]

    def _sit(self, s, table):
        for i in range(len(table.seats)):
            if table.seats[i] is None:
                table.seats[i] = s
                s.table = table.index
                s.seat = i
                return
        raise RuntimeError("table %d is full" % table.index)

    def level(self):
        level = RoyaleRules.stormLevel(self.hands_dealt // max(1, self._live_tables()), self.left, self.field)
        return RoyaleRules.level(level, 20)

    def _live_tables(self):
        return sum(1 for t in self.tables if t.count() > 0)

    # ---- input ---------------------------------------------------------

    def act(self, pid, action, amount, now, out):
        """A person's action; ignored unless it is their turn. Answers an
        error message for the app, or None."""
        s = self.by_id(pid)
        if s is None or s.table < 0:
            return "You are not at a table"
        t = self.tables[s.table]
        if not t.in_hand() or t.hand.toAct() != s.seat:
            return "It is not your turn"
        kind = _action(action)
        if kind is None:
            return "Unknown action"
        try:
            t.hand.act(s.seat, kind, amount)
        except Exception as e:
            # IllegalArgumentException / IllegalStateException: an action
            # the hand does not allow now, said in the engine's words.
            return _message(e)
        self._after_action(t, now, out)
        return None

    def set_present(self, pid, present):
        s = self.by_id(pid)
        if s is not None:
            s.present = present

    def tablemates(self, pid):
        """Who shares a table with this player, for chat and voice; empty
        once they are out."""
        s = self.by_id(pid)
        if s is None or s.table < 0:
            return []
        return [o.id for o in self.tables[s.table].seats if o is not None and not o.is_bot() and o.id != pid]

    def mate_at(self, pid, seat):
        """The person at ``seat`` of ``pid``'s table, or None for a bot, an
        empty seat or ``pid`` itself. Voice is addressed by seat, so no
        player ever learns another's account name."""
        s = self.by_id(pid)
        if s is None or s.table < 0:
            return None
        seats = self.tables[s.table].seats
        if seat < 0 or seat >= len(seats):
            return None
        o = seats[seat]
        return None if o is None or o.is_bot() or o.id == pid else o.id

    def seat_of(self, pid):
        s = self.by_id(pid)
        return -1 if s is None or s.table < 0 else s.seat

    # ---- time ----------------------------------------------------------

    def tick(self, now, out):
        for t in self.tables:
            if t.count() == 0:
                continue
            if t.in_hand():
                s = t.seats[t.hand.toAct()]
                if s is not None and s.is_bot() and now >= t.deadline:
                    s.bot.decide(t.hand, TellRead.NONE).applyTo(t.hand, s.seat)
                    self._after_action(t, now, out)
                elif s is not None and not s.is_bot() and (now >= t.deadline or not s.present):
                    # Out of time: check if free, otherwise fold.
                    a = ActionType.CHECK if t.hand.toCall() == 0 else ActionType.FOLD
                    t.hand.act(s.seat, a, 0)
                    self._after_action(t, now, out)
            elif now >= t.deadline and not self.over():
                self._start_hand(t, now, out)

    def over(self):
        return self.left <= 1

    def _start_hand(self, t, now, out):
        if t.count() < 2:
            # Alone: wait for the rebalance to bring company or move them.
            self._rebalance(now, out)
            if t.count() < 2:
                t.deadline = now + self.timing.next_hand_millis
                return
        stacks = [0 if s is None else s.chips for s in t.seats]
        t.button = self._next_occupied(t, t.button)
        b = self.level()
        t.hand = HoldemHand(stacks, t.button, b.smallBlind(), b.bigBlind(), b.ante(), Deck(self.random.nextLong()))
        t.hand_number += 1
        t.sent_events = 0
        self.hands_dealt += 1
        for s in t.seats:
            if s is not None:
                s.hands_played += 1
        self._after_action(t, now, out)

    @staticmethod
    def _next_occupied(t, start):
        n = len(t.seats)
        for k in range(1, n + 1):
            s = (start + k) % n
            if t.seats[s] is not None:
                return s
        return 0

    def _after_action(self, t, now, out):
        if t.hand.isComplete():
            for i in range(len(t.seats)):
                if t.seats[i] is not None:
                    t.seats[i].chips = int(t.hand.stack(i))
            self._broadcast(t, now, out)
            self._bust_and_balance(t, now, out)
            t.deadline = now + self.timing.next_hand_millis
        else:
            s = t.seats[t.hand.toAct()]
            t.deadline = now + (self.timing.bot_millis(self.random) if s is not None and s.is_bot()
                                else self.timing.turn_millis)
            self._broadcast(t, now, out)

    def _bust_and_balance(self, t, now, out):
        busted = [s for s in t.seats if s is not None and s.chips <= 0]
        # Two busted in one hand share no place: the lower seat takes the
        # worse one, which is arbitrary but stable.
        place = self.left
        for s in busted:
            t.seats[s.seat] = None
            s.table = -1
            s.seat = -1
            out.finished.append(Finish(s, place, self.kind, self.field, self.seconds(now)))
            place -= 1
            self.left -= 1
        if self.over():
            for s in self.players:
                if s.table >= 0:
                    out.finished.append(Finish(s, 1, self.kind, self.field, self.seconds(now)))
            out.over = True
            return
        self._rebalance(now, out)

    def _rebalance(self, now, out):
        """Applies the moves ``RoyaleRules.rebalance`` asks for whose source
        table is between hands. A player moved to a table mid-hand sits out
        until the next deal there."""
        counts = [t.count() for t in self.tables]
        for m in RoyaleRules.rebalance(counts):
            src = self.tables[int(m[0])]
            to = self.tables[int(m[1])]
            if src.in_hand() or to.count() >= TABLE_SIZE:
                continue
            mover = None
            for s in src.seats:
                if s is not None:
                    mover = s
            if mover is None:
                continue
            src.seats[mover.seat] = None
            self._sit(mover, to)
            if not mover.is_bot():
                out.send(mover.id, {"type": "moved", "table": to.index})
            self._broadcast(to, now, out)

    # ---- what people see ------------------------------------------------

    def _broadcast(self, t, now, out):
        events = [] if t.hand is None else list(t.hand.events())
        for viewer in t.seats:
            if viewer is not None and not viewer.is_bot():
                out.send(viewer.id, self.state(t, viewer, now, events))
        t.sent_events = len(events)

    def state(self, t, viewer, now, events):
        """The table as one person may see it: their own cards, and
        everyone's only once shown at showdown."""
        h = t.hand
        complete = h is not None and bool(h.isComplete())
        scores = h.scores() if complete else None
        showdown = scores is not None and any(int(x) != 0 for x in scores)
        b = self.level()
        f = {"type": "state", "game": self.id, "kind": self.kind, "table": t.index, "hand": t.hand_number,
             "you": viewer.seat, "left": self.left, "field": self.field,
             "smallBlind": int(b.smallBlind()), "bigBlind": int(b.bigBlind()), "ante": int(b.ante()),
             "button": t.button, "street": "WAITING" if h is None else str(h.street().name()),
             "toAct": -1 if h is None else int(h.toAct()), "clock": max(0, t.deadline - now),
             "pot": 0 if h is None else int(h.potTotal()), "board": _cards(None if h is None else h.board())}
        winnings = h.winnings() if complete else None
        seats = []
        for i in range(len(t.seats)):
            s = t.seats[i]
            if s is None:
                seats.append(None)
                continue
            dealt = h is not None and h.hole(i) is not None
            reveal = dealt and (s is viewer or (showdown and bool(h.isLive(i))))
            m = {"name": s.name, "bot": s.is_bot(), "chips": int(h.stack(i)) if dealt else s.chips,
                 "bet": int(h.streetBet(i)) if dealt and not complete else 0,
                 "folded": dealt and bool(h.hasFolded(i)), "allIn": dealt and bool(h.isAllIn(i)),
                 "dealt": dealt, "away": not s.present, "cards": _cards(h.hole(i)) if reveal else []}
            if winnings is not None:
                m["won"] = int(winnings[i])
            seats.append(m)
        f["seats"] = seats
        if h is not None and not complete and int(h.toAct()) == viewer.seat:
            f["legal"] = {"toCall": int(h.toCall()), "canRaise": bool(h.canRaise()),
                          "minRaise": int(h.minRaiseTo()), "maxRaise": int(h.maxRaiseTo())}
        f["events"] = [_event(events[i], viewer.seat) for i in range(t.sent_events, len(events))]
        return f

    def seconds(self, now):
        """Seconds the game has run, for the result record."""
        return int(max(1, min(rules.MAX_SECONDS, (now - self.started_at) // 1000)))


def _event(e, viewer_seat):
    kind = str(e.kind().name())
    m = {"kind": kind, "seat": int(e.seat()), "amount": int(e.amount())}
    if e.action() is not None:
        m["action"] = str(e.action().name())
    # Hole cards travel only to their owner.
    secret = kind == "DEAL_HOLE" and int(e.seat()) != viewer_seat
    m["cards"] = [] if secret else _cards(e.cards())
    return m


def _cards(cards):
    return [] if cards is None else [str(c.toString()) for c in cards]
