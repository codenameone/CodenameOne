"""Plays the server's table on a ``TableView``. Each ``state`` frame carries
the events since the last one; they become the same commands the local
driver gives for a game on the phone, so online and offline look alike. The
server numbers its seats from 0; the view always puts the player at its seat
0, so every seat is turned by the player's own.

The screen around the table is any object with
``yourTurn(toCall, canRaise, minRaise, maxRaise, pot, stack, already)`` and
``notYourTurn()``."""
from java.com.codenameone.examples.tells.poker import Card

from tells.net import tablesocket as ts
from tells.play import cast, hud
from tells.play import tableview as tv


def _cards(o):
    out = []
    for c in ts.list_(o):
        if isinstance(c, str):
            try:
                out.append(Card.parse(c))
            except ValueError:
                # Skip a card this build cannot read.
                pass
    return out


class OnlineDriver:
    def __init__(self, view, screen):
        self._view = view
        self._screen = screen
        self._game = None
        self._table = -1
        self._hand = -1
        self._you = 0
        self._names = [None] * tv.SEATS
        self._streetBets = [0] * tv.SEATS
        self._asked = False
        # The last frame, for the top strip.
        self.left = 0
        self.field = 0
        self.smallBlind = 0
        self.bigBlind = 0
        self.clock = 0

    def _seat(self, server):
        """The view seat a server seat sits at."""
        return (server - self._you) % tv.SEATS

    def seatOf(self, name):
        """The view seat of a name at this table, or -1."""
        for i in range(len(self._names)):
            if name is not None and name == self._names[i]:
                return i
        return -1

    def viewSeat(self, server):
        """The view seat of a server seat, for chat and emotes."""
        return -1 if server < 0 else self._seat(server)

    def serverSeat(self, viewSeat):
        """The server seat at a view seat."""
        return (viewSeat + self._you) % tv.SEATS

    def state(self, f):
        view = self._view
        g = ts.str_(f.get("game"))
        t = ts.num(f.get("table"))
        self._you = ts.num(f.get("you"))
        self.left = ts.num(f.get("left"))
        self.field = ts.num(f.get("field"))
        self.smallBlind = ts.num(f.get("smallBlind"))
        self.bigBlind = ts.num(f.get("bigBlind"))
        self.clock = ts.num(f.get("clock"))
        seats = ts.list_(f.get("seats"))
        newTable = g is None or g != self._game or t != self._table
        self._game = g
        self._table = t
        if newTable:
            self._hand = -1
        for s in range(tv.SEATS):
            m = ts.map_(seats[s]) if s < len(seats) else None
            v = self._seat(s)
            name = None if m is None else ts.str_(m.get("name"))
            changed = self._names[v] is not None if name is None else name != self._names[v]
            if newTable or changed:
                self._names[v] = name
                who = None if name is None or v == 0 else cast.byName(name, ts.bool_(m.get("bot")))
                view.seat(v, "You" if v == 0 else name, who, 0 if m is None else ts.num(m.get("chips")))
        h = ts.num(f.get("hand"))
        events = ts.list_(f.get("events"))
        street = ts.str_(f.get("street"))
        if h != self._hand and street != "WAITING":
            self._hand = h
            self._streetBets = [0] * tv.SEATS
            before = [0] * tv.SEATS
            for s in range(min(len(seats), tv.SEATS)):
                m = ts.map_(seats[s])
                if m is not None:
                    before[self._seat(s)] = ts.num(m.get("chips")) + ts.num(m.get("bet"))
            # Stack plus street bet is the stack before this street's bets,
            # which the events below then put back on the table one by one.
            view.newHand(self._seat(ts.num(f.get("button"))), before)
        for o in events:
            e = ts.map_(o)
            if e is not None:
                self._event(e)
        between = (street == "WAITING" or street == "SHOWDOWN"
                   or (len(events) == 0 and f.get("legal") is None and ts.num(f.get("toAct")) < 0))
        if between:
            for s in range(min(len(seats), tv.SEATS)):
                m = ts.map_(seats[s])
                if m is not None:
                    view.sync(self._seat(s), ts.num(m.get("chips")), ts.bool_(m.get("away")))
        toAct = ts.num(f.get("toAct"))
        view.turn(-1 if toAct < 0 else self._seat(toAct))
        legal = ts.map_(f.get("legal"))
        if legal is not None:
            self._asked = True
            you = self._you
            me = ts.map_(seats[you]) if 0 <= you < len(seats) else None
            self._screen.yourTurn(ts.num(legal.get("toCall")), ts.bool_(legal.get("canRaise")),
                                  ts.num(legal.get("minRaise")), ts.num(legal.get("maxRaise")),
                                  ts.num(f.get("pot")), 0 if me is None else ts.num(me.get("chips")),
                                  0 if me is None else ts.num(me.get("bet")))
        elif self._asked:
            self._asked = False
            self._screen.notYourTurn()

    def _event(self, e):
        view = self._view
        kind = ts.str_(e.get("kind"))
        v = self._seat(ts.num(e.get("seat")))
        amount = ts.num(e.get("amount"))
        cards = _cards(e.get("cards"))
        if kind == "POST":
            self._streetBets[v] += amount
            view.bet(v, amount, None)
        elif kind == "DEAL_HOLE":
            for k in range(2):
                view.dealHole(v, k, cards[k] if v == 0 and len(cards) > k else None)
        elif kind == "DEAL_BOARD":
            self._streetBets = [0] * tv.SEATS
            view.dealBoard(cards)
        elif kind == "ACTION":
            a = ts.str_(e.get("action"))
            if a == "FOLD":
                view.say(v, "FOLD", True)
            elif a == "CHECK":
                view.say(v, "CHECK", False)
            elif a == "CALL":
                self._streetBets[v] += amount
                view.bet(v, amount, "CALL")
            else:
                add = amount - self._streetBets[v]
                self._streetBets[v] = amount
                view.bet(v, add, "RAISE " + hud.format(amount))
        elif kind == "SHOW":
            view.reveal(v, cards)
        elif kind == "WIN":
            who = "You" if v == 0 else self._names[v]
            view.award(v, amount, "You take " + hud.format(amount) if v == 0
                       else str(who) + " takes " + hud.format(amount))
