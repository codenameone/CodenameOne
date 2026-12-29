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
"""``Rooms``: parties, quick-race queues and every race in progress.

All state is guarded by one re-entrant lock (Java's monitor): socket
callbacks and the ticker run on different threads. Database work and the
final messages of a race happen outside the lock, in ``tick``, so a slow
database never stalls the other races. Each call that needs the database
opens a session of its own, as the Java services open their own
transactions.
"""
import secrets
import sys
import threading
import time

from dash import clock, config, db, ids, rules
from dash.admin import admin_channel, flags
from dash.forge import levels
from dash.game import challenges, messages, protocol, results
from dash.game.race_room import RaceRoom
from dash.game.seat import Seat
from dash.social import crews

# The ticker runs every 50 ms and steps each race to the wall clock.
TICKER_MILLIS = 50
# How many ticks one ticker run may catch up, so a long pause cannot stall
# the server re-simulating minutes of race.
MAX_CATCH_UP = 30
# A quick race starts with this many runners, bots filling the gaps.
QUICK_RUNNERS = 4
BOT_NAMES = ("Pip", "Vector", "Juniper", "Bolt", "Mara")

# Never held while a database session is opened: a request may have the only
# connection and be waiting for this lock.
_lock = threading.RLock()
_by_id = {}
_by_player = {}
# Quick-race queues, one per level.
_queues = {}
# Parties by challenge code, and the code each member is in.
_parties = {}
_party_of = {}


class Waiting:
    def __init__(self, profile, session, since):
        self.profile = profile
        self.session = session
        self.since = since


class Party:
    """Friends gathered on one code before the host says go. Voice and chat
    work in the lobby too, so the party can talk before it races."""

    def __init__(self, code, url, host, level):
        self.code = code
        self.url = url
        self.host = host
        self.level = level
        self.members = []


def _bot_after_millis():
    return int(config.get("dash.race.bot-after-ms", "6000"))


def reset_for_tests():
    """Forgets every race, queue and party."""
    with _lock:
        _by_id.clear()
        _by_player.clear()
        _queues.clear()
        _parties.clear()
        _party_of.clear()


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
            send(session, messages.start(room, seat, room.started_at - clock.now()))
            return
        party = _parties.get(_party_of.get(username))
        if party is not None:
            for w in party.members:
                if w.profile.username == username:
                    w.session = session
            send(session, _party_message(party))


def disconnected(username, session):
    with _lock:
        admin_channel.remove(username, session)
        _remove_queued(username)
        room = _by_player.get(username)
        if room is not None:
            seat = room.seat_of(username)
            if room.seats[seat].session is session:
                room.seats[seat].session = None
        for r in _by_id.values():
            if session in r.spectators:
                r.spectators.remove(session)
        # A party member who drops keeps their place until the race starts
        # or they leave; the socket is simply gone until they reconnect.
        party = _parties.get(_party_of.get(username))
        if party is not None:
            for w in party.members:
                if w.session is session:
                    w.session = None


def kick(username):
    """Closes everything ``username`` has open: used when an admin suspends
    or bans."""
    session = None
    with _lock:
        _remove_queued(username)
        _leave_party(username)
        room = _by_player.get(username)
        if room is not None:
            s = room.seats[room.seat_of(username)]
            session = s.session
            s.left = True
    if session is not None:
        send(session, messages.simple(protocol.KICKED))
        session.close(4403, "suspended")


# ------------------------------------------------------------ parties


def host(player, session, level, crew):
    """Opens a party on ``level`` and answers its share link. With a
    ``crew`` code the host belongs to, the rest of that crew is pushed the
    invite."""
    ref = levels.normalize(level)
    if ref is None:
        send(session, messages.error("No such level"))
        return
    c = challenges.create(player.username)
    with _lock:
        if player.username in _by_player:
            return
        _leave_party(player.username)
        _remove_queued(player.username)
        party = Party(c["code"], c["url"], player.username, ref)
        party.members.append(Waiting(player, session, clock.now()))
        _parties[party.code] = party
        _party_of[player.username] = party.code
        _broadcast_party(party, _party_message(party))
    if crew is not None:
        s = db.session()
        try:
            crews.call_to_race(s, player.username, player.display_name, crew, c["code"])
            s.commit()
        finally:
            s.close()


def join(player, session, code):
    with _lock:
        party = None if code is None else _parties.get(code)
        if party is None or challenges.host_of(code) is None:
            send(session, messages.error("That party has closed"))
            return
        if player.username in _by_player:
            return
        if code == _party_of.get(player.username):
            send(session, _party_message(party))
            return
        if len(party.members) >= protocol.MAX_RUNNERS:
            send(session, messages.error("That party is full"))
            return
        _leave_party(player.username)
        _remove_queued(player.username)
        party.members.append(Waiting(player, session, clock.now()))
        _party_of[player.username] = code
        _broadcast_party(party, _party_message(party))
    challenges.joined_while_away(code, party.host, player.display_name)


def go(username, level):
    """The host starts the race. A party of one gets bots, so hosting alone
    is still a race."""
    with _lock:
        party = _parties.get(_party_of.get(username))
        if party is None or party.host != username:
            return
        ref = None if level is None else levels.normalize(level)
        if ref is None:
            ref = party.level
    resolved = _resolve(ref)
    with _lock:
        # Unless the party closed or started meanwhile.
        if _parties.get(party.code) is not party:
            return
        party.level = ref
        del _parties[party.code]
        for w in party.members:
            _party_of.pop(w.profile.username, None)
        challenges.used(party.code)
        _start(resolved, party.members, 2 if len(party.members) == 1 else len(party.members))


def _leave_party(username):
    code = _party_of.pop(username, None)
    party = None if code is None else _parties.get(code)
    if party is None:
        return None
    party.members = [w for w in party.members if w.profile.username != username]
    if len(party.members) == 0 or party.host == username:
        # The host leaving closes the party for everyone.
        del _parties[code]
        for w in party.members:
            _party_of.pop(w.profile.username, None)
            send(w.session, messages.error("The host closed the party"))
    else:
        _broadcast_party(party, _party_message(party))
    return party


def _party_message(party):
    names = [w.profile.display_name for w in party.members]
    players = [w.profile.username for w in party.members]
    return messages.party(party.code, party.url, party.level, party.host, names, players)


# ------------------------------------------------------------ quick races


def quick(player, session, level):
    with _lock:
        ref = levels.normalize(level)
        if ref is None:
            send(session, messages.error("No such level"))
            return
        if player.username in _by_player:
            return
        _remove_queued(player.username)
        _leave_party(player.username)
        q = _queues.get(ref)
        if q is None:
            q = []
            _queues[ref] = q
        q.append(Waiting(player, session, clock.now()))
        send(session, messages.simple(protocol.QUEUED))
    _match(clock.now())


def cancel(username):
    with _lock:
        _remove_queued(username)
        _leave_party(username)


def _remove_queued(username):
    for q in _queues.values():
        q[:] = [w for w in q if w.profile.username != username]


def _due(now):
    """The levels whose queue is full, or whose oldest player has waited
    ``bot-after-ms``."""
    for level in [k for k, q in _queues.items() if len(q) == 0]:
        del _queues[level]
    return [level for level, q in _queues.items()
            if len(q) >= QUICK_RUNNERS or now - q[0].since >= _bot_after_millis()]


def _match(now):
    """Starts a race for each queue that is due, with bots in the empty
    lanes."""
    with _lock:
        due = _due(now)
    if len(due) == 0:
        return
    resolved = {level: _resolve(level) for level in due}
    with _lock:
        # Another thread may have started one meanwhile.
        for level in _due(now):
            if level not in resolved:
                continue
            q = _queues[level]
            runners = []
            while len(q) > 0 and len(runners) < QUICK_RUNNERS:
                runners.append(q.pop(0))
            _start(resolved[level], runners, QUICK_RUNNERS)


def _resolve(level):
    s = db.session()
    try:
        return levels.resolve(s, level)
    except Exception:
        return None
    finally:
        s.close()


def _start(resolved, humans, runners):
    if resolved is None:
        for w in humans:
            send(w.session, messages.error("That level is no longer available"))
        return
    id = ids.next_id()[:24]
    # Eight random bytes, big endian: a Java long.
    seed = int.from_bytes(secrets.token_bytes(8), "big", signed=True)
    n = max(len(humans), min(runners, protocol.MAX_RUNNERS))
    seats = []
    avg = 0
    for w in humans:
        p = w.profile
        seats.append(Seat(p.username, p.display_name, p.runner, p.trophies, w.session))
        avg += p.trophies
    # Java's int division: trophies are never negative.
    avg = 0 if len(humans) == 0 else avg // len(humans)
    unsigned = seed & 0xFFFFFFFFFFFFFFFF
    for i in range(len(humans), n):
        seats.append(Seat("", BOT_NAMES[((unsigned >> 3) + i) % len(BOT_NAMES)], "", avg, None))
    room = RaceRoom(id, resolved.replay_level, resolved.level, resolved.catalog, seed, seats,
                    clock.now() + protocol.COUNTDOWN_MILLIS)
    _by_id[id] = room
    for st in seats:
        if not st.is_bot():
            _by_player[st.username] = room
    for i in range(n):
        send(seats[i].session, messages.start(room, i, protocol.COUNTDOWN_MILLIS))


# ------------------------------------------------------------ in a race


def input(username, bits):
    with _lock:
        room = _by_player.get(username)
        # An input during the countdown is stamped for tick INPUT_DELAY like
        # any other: everyone hears of it in time, so it is no head start.
        if room is None:
            return
        if room.intent(room.seat_of(username), bits):
            _flush(room)


def emote(username, name, emote):
    """Emotes, chat and voice signaling go to whoever shares a race or a
    party with the sender. Both carry the sender's display name, never the
    account name: that is an email address, and other runners see it."""
    if emote is None or len(emote) > 32:
        return
    with _lock:
        _relay(username, messages.emote(name, emote), False)


def chat(username, name, text):
    if text is None or len(text.strip()) == 0:
        return
    t = text[:200] if len(text) > 200 else text
    with _lock:
        _relay(username, messages.chat(name, t), False)


def voice(username, to, data):
    """One WebRTC signaling message to one peer. Only peers in the same race
    or party can be reached, so the socket is no relay for strangers."""
    if to is None or data is None or len(data) > protocol.MAX_MESSAGE:
        return
    with _lock:
        for s in _peers(username, to):
            send(s, messages.voice(username, data))


def mute(username, on):
    with _lock:
        _relay(username, messages.mute(username, on), True)


def _relay(username, msg, include_self):
    room = _by_player.get(username)
    if room is not None:
        for s in room.seats:
            if include_self or s.username != username:
                send(s.session, msg)
        return
    party = _parties.get(_party_of.get(username))
    if party is not None:
        for w in party.members:
            if include_self or w.profile.username != username:
                send(w.session, msg)


def _peers(username, to):
    out = []
    room = _by_player.get(username)
    if room is not None:
        seat = room.seat_of(to)
        if seat >= 0 and room.seats[seat].session is not None:
            out.append(room.seats[seat].session)
        return out
    party = _parties.get(_party_of.get(username))
    if party is not None and party.code == _party_of.get(to):
        for w in party.members:
            if w.profile.username == to and w.session is not None:
                out.append(w.session)
    return out


def sync(username, tick, hash):
    """A client's own hash at ``tick``. A mismatch means it computed a
    different race: it is sent the log again, and repeated mismatches raise
    a flag."""
    flag_reason = None
    race_id = None
    with _lock:
        room = _by_player.get(username)
        if room is None or hash is None:
            return
        ours = room.hashes.get(tick)
        if ours is None or messages.hex_of(ours) == hash:
            return
        seat = room.seat_of(username)
        s = room.seats[seat]
        s.desyncs += 1
        send(s.session, messages.start(room, seat, 0))
        if s.desyncs == 3:
            flag_reason = "Client state diverged from the server's three times in one race"
            race_id = room.id
    if flag_reason is not None:
        _flag(username, flag_reason, race_id)


def _flag(username, reason, race_id):
    s = db.session()
    try:
        flags.auto(s, username, reason, race_id)
        s.commit()
    finally:
        s.close()


def leave(username):
    with _lock:
        room = _by_player.get(username)
        if room is not None:
            room.seats[room.seat_of(username)].left = True
            del _by_player[username]
        _leave_party(username)
        _remove_queued(username)


def spectate(race_id, session):
    with _lock:
        room = _by_id.get(race_id)
        if room is None:
            return False
        room.spectators.append(session)
        send(session, messages.start(room, -1, room.started_at - clock.now()))
        return True


def party_code(username):
    with _lock:
        return _party_of.get(username, "")


def race_of(username):
    with _lock:
        room = _by_player.get(username)
        return "" if room is None else room.id


def live():
    """``LiveRaceDto`` of every race running."""
    with _lock:
        out = []
        for r in _by_id.values():
            out.append({"id": r.id, "level": r.level, "players": [s.username for s in r.seats],
                        "names": [s.name for s in r.seats], "tick": r.tick(),
                        "leader": r.seats[r.leader()].name, "bots": len(r.seats) - r.humans()})
        return out


def online():
    with _lock:
        waiting = sum(len(q) for q in _queues.values())
        return len(_by_player) + waiting + len(_party_of)


# ------------------------------------------------------------ the ticker


def ticker():
    tick(clock.now())


def tick(now):
    """Advances every race to where the wall clock says it should be, then
    records the ones that ended. Tests call this with their own clock."""
    ended = []
    _match(now)
    with _lock:
        for room in list(_by_id.values()):
            if now < room.started_at:
                continue
            due = (now - room.started_at) * rules.TICKS_PER_SECOND // 1000
            steps = 0
            while not room.is_over() and room.tick() < due and steps < MAX_CATCH_UP:
                _step(room)
                steps += 1
            if steps > 0:
                _flush(room)
            if room.is_over():
                ended.append(room)
        for room in ended:
            _detach(room)
    for room in ended:
        _finish(room)


def _step(room):
    room.step()
    if room.tick() % protocol.HASH_EVERY == 0:
        _broadcast_room(room, messages.hash(room.tick(), room.match.state_hash()))


def fast_forward(race_id):
    """Steps one room straight to the end without waiting for the clock;
    tests use it to run a whole race in milliseconds."""
    with _lock:
        room = _by_id.get(race_id)
        if room is None:
            return
        while not room.is_over():
            _step(room)
        _flush(room)
        # Taken out under the same lock, so this thread records it and a
        # caller reading the history straight after this returns finds it.
        _detach(room)
    _finish(room)


def _detach(room):
    _by_id.pop(room.id, None)
    for s in room.seats:
        if _by_player.get(s.username) is room:
            del _by_player[s.username]


def _finish(room):
    try:
        outcome = results.record(room)
    except Exception as failed:
        print("[race] could not record " + room.id + ": " + repr(failed), file=sys.stderr)
        outcome = [results.Outcome(0, 0) for _ in room.seats]
    places = room.places()
    scores = [room.match.score(i) for i in range(len(room.seats))]
    for i in range(len(room.seats)):
        s = room.seats[i]
        send(s.session, messages.end(room.id, places, scores, outcome[i].trophies, outcome[i].coins))
        if not s.is_bot() and s.floods >= 25:
            _flag(s.username, "Sent " + str(s.floods) + " inputs over the rate limit in one race", room.id)
    end = messages.end(room.id, places, scores, 0, 0)
    for s in room.spectators:
        send(s, end)


def _flush(room):
    msg = messages.ticks(room.tick(), room.log, room.sent)
    room.sent = len(room.log)
    room.last_sent_tick = room.tick()
    _broadcast_room(room, msg)


def _broadcast_room(room, msg):
    for s in room.seats:
        send(s.session, msg)
    for s in room.spectators:
        send(s, msg)


def _broadcast_party(party, msg):
    for w in party.members:
        send(w.session, msg)


def send(session, msg):
    # A seat with no session is a headless runner: a bot, a dropped player,
    # or a test driving the room directly.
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
        t = threading.Thread(target=_tick_forever, name="dash-rooms", daemon=True)
        _ticker.append(t)
    t.start()


def _tick_forever():
    time.sleep(TICKER_MILLIS / 1000.0)
    while True:
        started = time.time()
        try:
            ticker()
        except Exception as e:
            # A bad tick must not stop every race.
            print("[race] tick failed: " + repr(e), file=sys.stderr)
        time.sleep(max(0.0, TICKER_MILLIS / 1000.0 - (time.time() - started)))
