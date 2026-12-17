"""A session at a table on this phone: you in seat 0 and five characters
from ``cast``, playing hand after hand until you bust, take every chip, cash
out, or -- for the daily table -- the hands run out.

It is the game without the pictures. Time moves only when ``advance`` is
called, so the view drives it once a frame and a test drives it as fast as
it likes; both see exactly the same game for a seed. Every pause -- a bot
thinking, the cards being dealt, the showdown -- is game time.

The listener is any object with ``handStarted(hand)``, ``event(hand, e)``,
``says(seat, line)``, ``handOver(hand)`` and ``sessionOver(table)``. The
tell source, which the trainer installs, is a callable taking the hand and
answering a ``TellRead``."""
import math

from java.com.codenameone.examples.tells.api import ScoreBounds
from java.com.codenameone.examples.tells.poker import (ActionType, BlindLevel, Bot, Deck, HandEvent,
                                                      HoldemHand, RoyaleRules, SeededRandom, TellRead)

from tells.play import cast as cast_

SOLO = 0
TRAINER = 1
DAILY = 2
SEATS = 6
YOU = 0
# The daily table is this many hands, the same deals for everybody.
DAILY_HANDS = 30
# Blinds go up every this many hands.
HANDS_PER_LEVEL = 8
# The opening big blind.
START_BB = 20
# A session ends before the server stops believing it.
CLOSING_TIME = ScoreBounds.MAX_SECONDS - 120


class Table:
    def __init__(self, mode, seed):
        self.mode = mode
        self.seed = seed
        self._random = SeededRandom(seed)
        self.cast = cast_.table(SEATS, self._random)
        self._bots = [None] * SEATS
        self._stacks = [ScoreBounds.STARTING_STACK] * SEATS
        self._spoke = [False] * SEATS
        for i in range(SEATS):
            if i != YOU:
                self._bots[i] = Bot(self.cast[i].style, SeededRandom(self._random.nextLong()))
        self._listener = None
        self._tells = None
        self._hand = None
        self._seen = 0
        self._button = -1
        self._pause = 0.8
        self._shoves = 0
        # Hands dealt, hands you won a pot in, and seconds at the table.
        self.hands = 0
        self.wins = 0
        self.time = 0.0
        self.over = False
        # Whether the current hand's chips are in the stacks: a hand completes
        # on one tick and settles on a later one, so a cash-out in between
        # settles it first (see Table.java).
        self._settled = False
        # The poker face score for the session, 0 to 100; set by the trainer.
        self.faceScore = 0
        # The biggest pot you took, for the result card.
        self.biggestPot = 0
        self._rebuys = 0
        self._debt = 0
        self._autopilot = None

    def addRebuys(self, n):
        """Rebuy tokens from the shop: busting with one left puts a fresh
        stack in front of you. The house lends it, so it comes off the final
        score and a session never ends with more chips than it started with."""
        self._rebuys += max(0, n)

    def rebuysLeft(self):
        return self._rebuys

    def setAutopilot(self, bot):
        """Lets a bot play your seat: the lobby's table plays itself."""
        self._autopilot = bot

    def setListener(self, listener):
        self._listener = listener

    def setTellSource(self, tells):
        self._tells = tells

    def hand(self):
        """The hand in progress, or the last one; None before the first deal."""
        return self._hand

    def stack(self, seat):
        """A seat's chips: in the hand when one is going, else between hands."""
        if self._hand is not None and not self._hand.isComplete():
            return self._hand.stack(seat)
        return self._stacks[seat]

    def yourTurn(self):
        """True while the table waits for you."""
        return (not self.over and self._hand is not None and not self._hand.isComplete()
                and self._hand.toAct() == YOU and self._pause <= 0)

    def level(self):
        """The current blinds."""
        return RoyaleRules.level(self.hands // HANDS_PER_LEVEL, START_BB)

    def score(self):
        """What you finish with: your stack, less anything you have put into
        a hand still being played."""
        return max(0, self.stack(YOU) - self._debt)

    def seconds(self):
        """Seconds rounded up, as the server is told."""
        return max(1, int(math.ceil(self.time)))

    # ---- the clock ------------------------------------------------------

    def advance(self, dt):
        """Moves the table on by ``dt`` seconds."""
        if self.over:
            return
        self.time += dt
        self._pause -= dt
        if self.time >= CLOSING_TIME:
            self._end()
            return
        if self._pause > 0:
            return
        hand = self._hand
        if hand is None or hand.isComplete():
            if hand is not None:
                self._settle()
            if not self.over:
                self._deal()
            return
        seat = hand.toAct()
        if seat == YOU and self._autopilot is not None:
            self._autopilot.decide(hand, TellRead.NONE).applyTo(hand, YOU)
            self._pause = self._thinkTime()
            self._flush()
            return
        if seat < 0 or seat == YOU:
            return
        read = TellRead.NONE if self._tells is None else self._tells(hand)
        self._bots[seat].decide(hand, TellRead.NONE if read is None else read).applyTo(hand, seat)
        self._pause = self._thinkTime()
        self._flush()

    def act(self, type_, raiseTo):
        """Your action. Answers False when it is not your turn or not legal."""
        if not self.yourTurn():
            return False
        hand = self._hand
        toCall = hand.toCall()
        try:
            hand.act(YOU, type_, raiseTo)
        except ValueError:
            return False
        if type_ == ActionType.FOLD and 0 < toCall <= self.level().bigBlind():
            self._heckle(cast_.YOU_FOLDED_SMALL)
        if hand.isAllIn(YOU) and type_ != ActionType.FOLD:
            self._heckle(cast_.YOU_SHOVED)
        self._pause = 0.3
        self._flush()
        return True

    def cashOut(self):
        """Leaves the table with what you have."""
        if not self.over and self._hand is not None and self._hand.isComplete() and not self._settled:
            self._settle()
        self._end()

    # ---- inside the clock -----------------------------------------------

    def _deal(self):
        self._button = self._nextWithChips(self._button)
        lv = self.level()
        self._hand = HoldemHand(list(self._stacks), self._button, lv.smallBlind(), lv.bigBlind(), lv.ante(),
                                Deck(self._random.nextLong()))
        self._settled = False
        self._seen = 0
        self.hands += 1
        for i in range(SEATS):
            self._spoke[i] = False
        if self._listener is not None:
            self._listener.handStarted(self._hand)
        self._pause = 0.0
        self._flush()

    def _settle(self):
        self._settled = True
        hand = self._hand
        won = hand.winnings()
        before = self._stacks[YOU]
        for i in range(SEATS):
            self._stacks[i] = hand.stack(i)
        if won is not None and won[YOU] > 0:
            self.wins += 1
            self.biggestPot = max(self.biggestPot, won[YOU])
        self._reactToResult(won, before)
        if self._listener is not None:
            self._listener.handOver(hand)
        if self._stacks[YOU] == 0 and self._rebuys > 0 and self.mode != DAILY:
            self._rebuys -= 1
            self._debt += ScoreBounds.STARTING_STACK
            self._stacks[YOU] = ScoreBounds.STARTING_STACK
            self._heckle(cast_.YOU_REBOUGHT)
        if self._stacks[YOU] == 0:
            self._heckle(cast_.YOU_BUSTED)
            self._end()
            return
        left = 0
        for i in range(SEATS):
            if self._stacks[i] > 0:
                left += 1
        if left < 2 or (self.mode == DAILY and self.hands >= DAILY_HANDS):
            self._end()

    def _end(self):
        if self.over:
            return
        self.over = True
        if self._listener is not None:
            self._listener.sessionOver(self)

    def _flush(self):
        """Hands new events to the listener and makes the table wait long
        enough for the view to show them."""
        hand = self._hand
        events = hand.events()
        wait = 0.0
        n = events.size()
        while self._seen < n:
            e = events.get(self._seen)
            self._seen += 1
            k = e.kind()
            if k == HandEvent.Kind.DEAL_HOLE:
                wait += 0.18
            elif k == HandEvent.Kind.DEAL_BOARD:
                wait += 0.7
            elif k == HandEvent.Kind.SHOW:
                wait += 0.5
            elif k == HandEvent.Kind.WIN:
                wait += 1.2
            if k == HandEvent.Kind.ACTION and e.seat() != YOU:
                self._react(e)
            if self._listener is not None:
                self._listener.event(hand, e)
        self._pause = max(self._pause, wait)
        if hand.isComplete():
            # Long enough to see who won before the cards go.
            self._pause = max(self._pause, 2.6)

    def _thinkTime(self):
        # A bot that has to decide something takes longer than one checking.
        return 0.6 + self._random.nextInt(900) / 1000.0

    def _nextWithChips(self, frm):
        for i in range(1, SEATS + 1):
            s = (frm + i + SEATS) % SEATS
            if self._stacks[s] > 0:
                return s
        return 0

    # ---- the mouths ------------------------------------------------------

    def _react(self, e):
        seat = e.seat()
        if self._hand.isAllIn(seat) and e.action() != ActionType.FOLD:
            self._shoves += 1
            self._say(seat, cast_.SHOVED, 1 if self._shoves >= 5 else 3)
        elif e.action() == ActionType.FOLD:
            self._say(seat, cast_.FOLDED, 9)
        elif self.cast[seat].smokes():
            self._say(seat, cast_.SAL_SMOKES, 7)

    def _reactToResult(self, won, youBefore):
        if won is None:
            return
        pot = 0
        for w in won:
            pot += w
        if pot < self.level().bigBlind() * 10:
            return
        for i in range(1, SEATS):
            if won[i] > 0:
                self._say(i, cast_.WON_BIG, 2)
            elif self._hand.isLive(i) and not self._hand.hasFolded(i):
                self._say(i, cast_.LOST_BIG, 2)

    def _say(self, seat, lines, oneIn):
        """One in ``oneIn`` times, a character says a line from ``lines``;
        never twice in a hand."""
        if seat == YOU or self._spoke[seat] or self._listener is None or self._random.nextInt(oneIn) != 0:
            return
        self._spoke[seat] = True
        self._listener.says(seat, lines[self._random.nextInt(len(lines))])

    def _heckle(self, lines):
        """The table has something to say about you; whoever has not spoken."""
        for i in range(1, SEATS):
            s = 1 + (i + self.hands) % (SEATS - 1)
            if self._stacks[s] > 0 and not self._spoke[s]:
                self._say(s, lines, 2)
                return
