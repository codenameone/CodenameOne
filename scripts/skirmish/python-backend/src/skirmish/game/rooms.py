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
"""``Rooms``: matchmaking and every match in progress.

All state is guarded by one re-entrant lock (Java's monitor): socket
callbacks and the ticker run on different threads. Database work and the
final messages of a match happen outside the lock, in ``tick``, so a slow
database never stalls the other matches. Each call that needs the database
opens a session of its own, as the Java services open their own
transactions.
"""
import secrets
import sys
import threading
import time

from skirmish import clock, config, db, ids, rules
from skirmish.account import lists
from skirmish.admin import admin_channel, flags
from skirmish.game import challenges, messages, protocol, results
from skirmish.game.match_room import MatchRoom
from skirmish.game.seat import Seat

# A match ticks at the rules' rate: 50 ms.
TICK_MILLIS = 1000 // rules.TICKS_PER_SECOND
# How many ticks one ticker run may catch up, so a long pause cannot stall
# the server re-simulating minutes of match.
MAX_CATCH_UP = 10
BOT_NAME = "Training Bot"

# Never held while a database session is opened: a request may have the only
# connection and be waiting for this lock.
_lock = threading.RLock()
_by_id = {}
_by_player = {}
_queue = []
_challenge_waits = {}


class Waiting:
    def __init__(self, profile, session, since):
        self.profile = profile
        self.session = session
        self.since = since


def _bot_after_millis():
    return int(config.get("skirmish.match.bot-after-ms", "8000"))


def reset_for_tests():
    """Forgets every match and queue."""
    with _lock:
        _by_id.clear()
        _by_player.clear()
        del _queue[:]
        _challenge_waits.clear()


# ------------------------------------------------------------ connections


def connected(username, admin, session):
    with _lock:
        if admin:
            admin_channel.add(username, session)
        room = _by_player.get(username)
        if room is not None:
            # Back from a drop: the new socket gets the whole log and
            # catches up.
            seat = room.seat_of(username)
            room.seats[seat].session = session
            send(session, messages.start(room, seat))


def disconnected(username, session):
    with _lock:
        admin_channel.remove(username, session)
        _remove_waiting(username)
        room = _by_player.get(username)
        if room is not None:
            seat = room.seat_of(username)
            if room.seats[seat].session is session:
                room.seats[seat].session = None
        for r in _by_id.values():
            if session in r.spectators:
                r.spectators.remove(session)


def kick(username):
    """Closes everything ``username`` has open: used when an admin suspends
    or bans."""
    session = None
    with _lock:
        _remove_waiting(username)
        room = _by_player.get(username)
        if room is not None:
            seat = room.seat_of(username)
            session = room.seats[seat].session
            if room.forfeit < 0 and not room.match.over():
                room.forfeit = seat
    if session is not None:
        send(session, messages.simple(protocol.KICKED))
        session.close(4403, "suspended")


# ------------------------------------------------------------ matchmaking


def queue(player, session):
    with _lock:
        if player.username in _by_player:
            return
        _remove_waiting(player.username)
        _queue.append(Waiting(player, session, clock.now()))
        send(session, messages.simple(protocol.QUEUED))
        _pair(clock.now())


def challenge(player, session, code):
    with _lock:
        host = challenges.host_of(code)
        if host is None:
            send(session, messages.error("That challenge has expired"))
            return
        if player.username in _by_player:
            return
        other = _challenge_waits.get(code)
        if other is None or other.profile.username == player.username:
            _challenge_waits[code] = Waiting(player, session, clock.now())
            send(session, messages.simple(protocol.QUEUED))
        else:
            del _challenge_waits[code]
            challenges.used(code)
            _start(other, Waiting(player, session, clock.now()))
            return
    if host != player.username:
        challenges.joined_while_away(code, host, player.display_name)


def cancel(username):
    with _lock:
        _remove_waiting(username)


def _remove_waiting(username):
    _queue[:] = [w for w in _queue if w.profile.username != username]
    for code in [c for c, w in _challenge_waits.items() if w.profile.username == username]:
        del _challenge_waits[code]


def _pair(now):
    """Pairs waiting players whose trophies are close. The window widens the
    longer they wait; after the bot delay alone, a player gets the bot."""
    i = 0
    while i < len(_queue):
        a = _queue[i]
        for j in range(i + 1, len(_queue)):
            b = _queue[j]
            waited = min(now - a.since, now - b.since) // 1000
            window = 100 + 25 * waited
            if abs(a.profile.trophies - b.profile.trophies) <= window:
                del _queue[j]
                del _queue[i]
                _start(a, b)
                _pair(now)
                return
        if now - a.since >= _bot_after_millis():
            del _queue[i]
            _start(a, None)
            _pair(now)
            return
        i += 1


def _start(a, b):
    id = ids.next_id()[:24]
    seed = int.from_bytes(secrets.token_bytes(8), "big", signed=True)
    s0 = _seat(a)
    s1 = Seat("", BOT_NAME, rules.starter_deck(), a.profile.trophies, None) if b is None else _seat(b)
    room = MatchRoom(id, seed, s0, s1, clock.now())
    _by_id[id] = room
    _by_player[s0.username] = room
    if not s1.is_bot():
        _by_player[s1.username] = room
    for i in range(2):
        if room.seats[i].session is not None:
            send(room.seats[i].session, messages.start(room, i))


def _seat(w):
    return Seat(w.profile.username, w.profile.display_name, lists.split(w.profile.deck), w.profile.trophies,
                w.session)


# ------------------------------------------------------------ in a match


def play(username, card, x, y):
    with _lock:
        room = _by_player.get(username)
        if room is None:
            return
        if room.intent(room.seat_of(username), card, x, y):
            _flush(room)


def emote(username, emote):
    with _lock:
        room = _by_player.get(username)
        if room is None or emote is None or len(emote) > 32:
            return
        _broadcast(room, messages.emote(room.seat_of(username), emote))


def sync(username, tick, hash):
    """A client's own hash at ``tick``. A mismatch means it computed a
    different match: it is sent the log again, and repeated mismatches raise
    a flag."""
    flag_reason = None
    with _lock:
        room = _by_player.get(username)
        if room is None or hash is None:
            return
        ours = room.hashes.get(tick)
        if ours is None or rules.hex_hash(ours) == hash:
            return
        seat = room.seat_of(username)
        s = room.seats[seat]
        s.desyncs += 1
        if s.session is not None:
            send(s.session, messages.start(room, seat))
        if s.desyncs == 3:
            flag_reason = "Client state diverged from the server's three times in one match"
    if flag_reason is not None:
        _flag(username, flag_reason, match_of(username))


def _flag(username, reason, match_id):
    s = db.session()
    try:
        flags.auto(s, username, reason, match_id)
        s.commit()
    finally:
        s.close()


def leave(username):
    with _lock:
        room = _by_player.get(username)
        if room is not None and room.forfeit < 0 and not room.match.over():
            room.forfeit = room.seat_of(username)


def spectate(match_id, session):
    with _lock:
        room = _by_id.get(match_id)
        if room is None:
            return False
        room.spectators.append(session)
        send(session, messages.start(room, -1))
        return True


def match_of(username):
    with _lock:
        room = _by_player.get(username)
        return "" if room is None else room.id


def cheapest_in_hand(username):
    """The cheapest card ``username`` holds right now, or None outside a
    match."""
    with _lock:
        room = _by_player.get(username)
        if room is None:
            return None
        best = None
        for c in room.match.hand(room.seat_of(username)):
            if best is None or rules.card_cost(c) < rules.card_cost(best):
                best = c
        return best


def live():
    """``LiveMatchDto`` of every match running."""
    with _lock:
        out = []
        for r in _by_id.values():
            out.append({"id": r.id, "player0": r.seats[0].username, "player1": r.seats[1].username,
                        "name0": r.seats[0].name, "name1": r.seats[1].name, "tick": r.match.tick(),
                        "crowns0": r.match.crowns(0), "crowns1": r.match.crowns(1), "bot": r.seats[1].is_bot()})
        return out


def online():
    with _lock:
        return len(_by_player) + len(_queue)


# ------------------------------------------------------------ the ticker


def ticker():
    tick(clock.now())


def tick(now):
    """Advances every match to where the wall clock says it should be, then
    records the ones that ended. Tests call this with their own clock."""
    ended = []
    with _lock:
        _pair(now)
        for room in list(_by_id.values()):
            due = (now - room.started_at) // TICK_MILLIS
            steps = 0
            while not room.is_over() and room.match.tick() < due and steps < MAX_CATCH_UP:
                _step(room)
                steps += 1
            if steps > 0 and (room.match.tick() - room.last_sent_tick >= 2 or room.sent < int(room.log.size())):
                _flush(room)
            if room.is_over():
                ended.append(room)
        for room in ended:
            _detach(room)
    for room in ended:
        _finish(room)


def _step(room):
    room.step()
    if room.match.tick() % protocol.HASH_EVERY == 0:
        _broadcast(room, messages.hash(room.match.tick(), room.match.state_hash()))


def fast_forward(match_id):
    """Steps one room straight to the end without waiting for the clock;
    tests use it to play a whole match in milliseconds."""
    with _lock:
        room = _by_id.get(match_id)
        if room is None:
            return
        while not room.is_over():
            _step(room)
        _flush(room)
        # Taken out under the same lock, so this thread records it and a
        # caller reading the history straight after this returns finds it.
        _detach(room)
    _finish(room)
    tick(clock.now())


def _detach(room):
    """Removes an ended room from both indexes; the caller holds the lock
    and records the room once it has released it."""
    _by_id.pop(room.id, None)
    for s in room.seats:
        if _by_player.get(s.username) is room:
            del _by_player[s.username]


def _finish(room):
    try:
        outcome = results.record(room)
    except Exception as failed:
        print("[match] could not record " + room.id + ": " + repr(failed), file=sys.stderr)
        outcome = [results.Outcome(0, 0), results.Outcome(0, 0)]
    result = room.result()
    c0 = room.match.crowns(0)
    c1 = room.match.crowns(1)
    for i in range(2):
        s = room.seats[i]
        if s.session is not None:
            send(s.session, messages.end(result, c0, c1, outcome[i].trophies, outcome[i].coins, room.id))
        if not s.is_bot() and s.rejected + s.floods >= 25:
            _flag(s.username, "Sent " + str(s.rejected + s.floods) + " invalid or excess plays in one match",
                  room.id)
    end = messages.end(result, c0, c1, 0, 0, room.id)
    for s in room.spectators:
        send(s, end)


def _flush(room):
    msg = messages.ticks(room.match.tick(), room.log, room.sent)
    room.sent = int(room.log.size())
    room.last_sent_tick = room.match.tick()
    _broadcast(room, msg)


def _broadcast(room, msg):
    for s in room.seats:
        if s.session is not None:
            send(s.session, msg)
    for s in room.spectators:
        send(s, msg)


def send(session, msg):
    # A seat with no session is a headless player: the bot, or a test
    # driving the room directly.
    try:
        if session is not None and session.is_open():
            session.send_text(msg)
    except Exception:
        # The socket is going away; its close callback cleans up.
        pass


# The ticker thread, started by the entry point once per process.
_ticker = []


def start_ticker():
    """Runs ``ticker`` every 50 ms on a thread of its own."""
    with _lock:
        if _ticker:
            return
        t = threading.Thread(target=_tick_forever, name="skirmish-rooms", daemon=True)
        _ticker.append(t)
    t.start()


def _tick_forever():
    time.sleep(TICK_MILLIS / 1000.0)
    while True:
        started = time.time()
        try:
            ticker()
        except Exception as e:
            # A bad tick must not stop every match.
            print("[match] tick failed: " + repr(e), file=sys.stderr)
        time.sleep(max(0.0, TICK_MILLIS / 1000.0 - (time.time() - started)))
