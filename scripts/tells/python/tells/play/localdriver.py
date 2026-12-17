"""Plays a ``table.Table`` on a ``TableView``: every event of the hand
becomes something the view shows. It is the table's listener for a game on
this phone; the online driver does the same job for the server's events.

The screen around the table is any object with ``yourTurn(hand)``,
``handOver(hand)`` and ``sessionOver(table)``."""
from java.com.codenameone.examples.tells.poker import ActionType, HandEvaluator, HandEvent

from tells.play import hud
from tells.play import table as tb


def winLine(hand, seat, name):
    """"Cigar Sal wins with a flush" -- or "takes it" when nobody showed."""
    scores = hand.scores()
    you = seat == tb.YOU
    if scores is None or scores[seat] == 0:
        return "You take it down" if you else name + " takes it"
    return (("You win with " if you else name + " wins with ")
            + withArticle(HandEvaluator.category(scores[seat]).label()))


def withArticle(label):
    """"Flush" as "a flush", "Two pair" as "two pair"."""
    if len(label) == 0:
        return label
    first = label[0]
    rest = first.lower() + label[1:]
    if (label.startswith("Two") or label.startswith("Three") or label.startswith("Four")
            or label.startswith("High")):
        return rest
    return ("an " if first in "AEIOU" else "a ") + rest


class LocalDriver:
    def __init__(self, table, view, screen):
        self._table = table
        self._view = view
        self._screen = screen
        self._streetBets = [0] * tb.SEATS
        self._askedThisTurn = False
        table.setListener(self)
        view.setTicker(self.tick)
        for i in range(tb.SEATS):
            you = i == tb.YOU
            view.seat(i, "You" if you else table.cast[i].name, None if you else table.cast[i], table.stack(i))

    def getTable(self):
        return self._table

    def tick(self, dt):
        table = self._table
        table.advance(dt)
        mine = table.yourTurn()
        if mine and not self._askedThisTurn:
            self._askedThisTurn = True
            self._view.turn(tb.YOU)
            if self._screen is not None:
                self._screen.yourTurn(table.hand())
        elif not mine and self._askedThisTurn:
            self._askedThisTurn = False
        h = table.hand()
        if h is not None and not h.isComplete() and not mine and h.toAct() > 0:
            self._view.turn(h.toAct())

    def act(self, type_, raiseTo):
        """Your action, from the buttons."""
        ok = self._table.act(type_, raiseTo)
        if ok:
            self._askedThisTurn = False
            self._view.turn(-1)
        return ok

    # ---- the table's listener ----------------------------------------------

    def handStarted(self, hand):
        self._streetBets = [0] * tb.SEATS
        # The hand has already posted its blinds; the view is told the
        # stacks before them and sees the posts as bets.
        before = [hand.stack(i) for i in range(tb.SEATS)]
        events = hand.events()
        for k in range(events.size()):
            e = events.get(k)
            if e.kind() == HandEvent.Kind.POST:
                before[e.seat()] += e.amount()
        self._view.newHand(hand.button(), before)

    def event(self, hand, e):
        seat = e.seat()
        k = e.kind()
        view = self._view
        if k == HandEvent.Kind.POST:
            self._streetBets[seat] += e.amount()
            view.bet(seat, e.amount(), None)
        elif k == HandEvent.Kind.DEAL_HOLE:
            cards = e.cards()
            for i in range(len(cards)):
                view.dealHole(seat, i, cards[i] if seat == tb.YOU else None)
        elif k == HandEvent.Kind.DEAL_BOARD:
            self._streetBets = [0] * tb.SEATS
            view.dealBoard(e.cards())
        elif k == HandEvent.Kind.ACTION:
            self._action(hand, seat, e)
        elif k == HandEvent.Kind.SHOW:
            view.reveal(seat, e.cards())
        elif k == HandEvent.Kind.WIN:
            who = self._table.cast[seat]
            view.award(seat, e.amount(), winLine(hand, seat, "You" if who is None else who.name))

    def _action(self, hand, seat, e):
        a = e.action()
        view = self._view
        if a == ActionType.FOLD:
            view.say(seat, "FOLD", True)
        elif a == ActionType.CHECK:
            view.say(seat, "CHECK", False)
        elif a == ActionType.CALL:
            self._streetBets[seat] += e.amount()
            view.bet(seat, e.amount(), "ALL IN" if hand.isAllIn(seat) else "CALL")
        else:
            add = e.amount() - self._streetBets[seat]
            self._streetBets[seat] = e.amount()
            view.bet(seat, add, "ALL IN" if hand.isAllIn(seat) else "RAISE " + hud.format(e.amount()))

    def says(self, seat, line):
        self._view.speak(seat, line)

    def handOver(self, hand):
        if self._screen is not None:
            self._screen.handOver(hand)

    def sessionOver(self, t):
        self._view.turn(-1)
        if self._screen is not None:
            self._screen.sessionOver(t)
