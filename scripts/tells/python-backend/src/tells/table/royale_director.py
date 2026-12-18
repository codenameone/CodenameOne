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
"""``RoyaleDirector``: the online lobby, private rooms and running games.

Every public method takes the one lock, changes state, collects the frames
to send in an ``Out``, and sends them after letting go -- so a slow socket
never holds up a table. ``tick`` is called every 200 ms by ``start_ticker``
(the Java server's ``@Scheduled(fixedDelay = 200, initialDelay = 1000)``).
"""
import secrets
import threading
import time

from java.com.codenameone.examples.tells.poker import Bot, Personality, SeededRandom

from tells import clock, db, rules
from tells.run import runs
from tells.table import table_hub
from tells.table.royale_game import TABLE_SIZE, Out, RoyaleGame, write
from tells.table.seated import Seated
from tells.table.timing import Timing

BOT_NAMES = ["Cigar Sal", "Grandma Bluff", "Lucky Lou", "The Accountant", "Disco Dave",
             "Slow-Roll Rhonda", "Captain Fold", "Professor Tilt", "Moneybags Mo", "Nervous Ned",
             "Duchess Deuce", "Big Stack Stan"]

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ"


class _Room:
    def __init__(self, code, host):
        self.code = code
        self.host = host
        # username -> display name, in the order they joined.
        self.members = {}


_lock = threading.RLock()
_lobby = {}
_rooms = {}
_games = {}
_game_of = {}
_state = {"timing": Timing(), "lobby_opened_at": -1, "counter": 0}


def set_timing(timing):
    with _lock:
        _state["timing"] = timing


def queue(username, name):
    out = Out()
    with _lock:
        if username in _game_of:
            _resend(username, out)
        else:
            _leave_waiting(username)
            now = clock.now()
            if not _lobby:
                _state["lobby_opened_at"] = now
            _lobby[username] = name
            _lobby_frames(now, out)
            if len(_lobby) >= _state["timing"].field:
                _start_royale(now, out)
    _deliver(out)


def open_private(username, name):
    out = Out()
    code = _code()
    with _lock:
        if username in _game_of:
            _resend(username, out)
            code = None
        else:
            _leave_waiting(username)
            room = _Room(code, username)
            room.members[username] = name
            _rooms[code] = room
            _room_frames(room, out)
    _deliver(out)
    return code


def join_private(username, name, code):
    out = Out()
    error = None
    with _lock:
        room = None if code is None else _rooms.get(code)
        if username in _game_of:
            error = "Finish the game you are in first"
        elif room is None:
            error = "No table with that code"
        elif len(room.members) >= TABLE_SIZE:
            error = "That table is full"
        else:
            _leave_waiting(username)
            room.members[username] = name
            _room_frames(room, out)
    _deliver(out)
    return error


def start_private(username):
    out = Out()
    error = None
    with _lock:
        room = None
        for r in _rooms.values():
            if r.host == username:
                room = r
        if room is None:
            error = "You are not hosting a table"
        else:
            del _rooms[room.code]
            seated = [Seated(u, n, None, rules.STARTING_STACK) for u, n in room.members.items()]
            r = SeededRandom(_seed())
            _add_bots(seated, 4, r)
            _begin("PRIVATE", seated, r, clock.now(), out)
    _deliver(out)
    return error


def act(username, action, amount):
    out = Out()
    with _lock:
        g = _game_of.get(username)
        error = "You are not in a game" if g is None else g.act(username, action, amount, clock.now(), out)
        if g is not None:
            _settle(g, out)
    _deliver(out)
    return error


def mate_at(username, seat):
    with _lock:
        g = _game_of.get(username)
        return None if g is None else g.mate_at(username, seat)


def seat_of(username):
    with _lock:
        g = _game_of.get(username)
        return -1 if g is None else g.seat_of(username)


def tablemates(username):
    with _lock:
        g = _game_of.get(username)
        return [] if g is None else g.tablemates(username)


def away(username):
    out = Out()
    with _lock:
        _leave_waiting(username)
        _lobby_frames(clock.now(), out)
        g = _game_of.get(username)
        if g is not None:
            g.set_present(username, False)
    _deliver(out)


def back(username):
    out = Out()
    with _lock:
        g = _game_of.get(username)
        if g is not None:
            g.set_present(username, True)
            _resend(username, out)
    _deliver(out)


def playing(username):
    with _lock:
        return username in _game_of


def tick(now):
    out = Out()
    with _lock:
        if _lobby and now - _state["lobby_opened_at"] >= _state["timing"].lobby_millis:
            _start_royale(now, out)
        for g in list(_games.values()):
            g.tick(now, out)
            _settle(g, out)
    _deliver(out)


def games_running():
    with _lock:
        return len(_games)


_ticker = []


def start_ticker():
    """Ticks every game every 200 ms on a thread of its own, once per
    process."""
    with _lock:
        if _ticker:
            return
        t = threading.Thread(target=_tick_forever, name="royale-director", daemon=True)
        _ticker.append(t)
    t.start()


def _tick_forever():
    time.sleep(1.0)
    while True:
        try:
            tick(clock.now())
        except Exception as e:  # a bad tick must not stop every table
            print("RoyaleDirector tick failed: %r" % (e,))
        time.sleep(0.2)


def _start_royale(now, out):
    seated = [Seated(u, n, None, rules.STARTING_STACK) for u, n in _lobby.items()]
    _lobby.clear()
    r = SeededRandom(_seed())
    _add_bots(seated, _state["timing"].field, r)
    _begin("ROYALE", seated, r, now, out)


def _begin(kind, seated, r, now, out):
    _state["counter"] += 1
    gid = "g%d" % _state["counter"]
    g = RoyaleGame(gid, kind, seated, _state["timing"], r.nextLong(), now)
    _games[gid] = g
    for s in g.people():
        _game_of[s.id] = g
        out.send(s.id, {"type": "start", "game": gid, "kind": kind, "field": g.field, "table": s.table})


def _add_bots(seated, up_to, r):
    styles = list(Personality.values())
    n = 0
    while len(seated) < up_to:
        name = BOT_NAMES[(n + int(r.nextInt(len(BOT_NAMES)))) % len(BOT_NAMES)]
        for s in seated:
            if s.name == name:
                name = "%s %d" % (name, n + 2)
                break
        style = styles[int(r.nextInt(len(styles)))]
        seated.append(Seated("bot:%d" % n, name, Bot(style, SeededRandom(r.nextLong())), rules.STARTING_STACK))
        n += 1


def _settle(g, out):
    for f in out.finished:
        if not f.who.is_bot() and _game_of.get(f.who.id) is g:
            del _game_of[f.who.id]
    if out.over or g.over():
        _games.pop(g.id, None)
        for s in g.people():
            if _game_of.get(s.id) is g:
                del _game_of[s.id]


def _resend(username, out):
    g = _game_of[username]
    out.send(username, {"type": "start", "game": g.id, "kind": g.kind, "field": g.field})


def _leave_waiting(username):
    if _lobby.pop(username, None) is not None and not _lobby:
        _state["lobby_opened_at"] = -1
    for room in list(_rooms.values()):
        if room.members.pop(username, None) is not None and room.host == username:
            _rooms.pop(room.code, None)


def _lobby_frames(now, out):
    left = max(0, _state["timing"].lobby_millis - (now - _state["lobby_opened_at"]))
    names = list(_lobby.values())
    for u in list(_lobby.keys()):
        out.send(u, {"type": "lobby", "players": names, "field": _state["timing"].field, "startsIn": left})


def _room_frames(room, out):
    names = list(room.members.values())
    for u in list(room.members.keys()):
        out.send(u, {"type": "room", "code": room.code, "players": names, "host": room.host == u})


def _code():
    while True:
        b = secrets.token_bytes(6)
        c = "".join(ALPHABET[x % len(ALPHABET)] for x in b)
        with _lock:
            if c not in _rooms:
                return c


def _seed():
    """Eight random bytes as a Java long."""
    v = secrets.randbits(64)
    return v - (1 << 64) if v >= 1 << 63 else v


def _deliver(out):
    for username, text in out.frames:
        table_hub.send(username, text)
    for f in out.finished:
        if f.who.is_bot():
            continue
        coins = 0
        if f.kind == "ROYALE":
            s = db.session()
            try:
                coins = runs.record_royale(s, f.who.id, f.place, f.field, f.who.hands_played, f.seconds)
                s.commit()
            except Exception:
                s.rollback()
                coins = 0
            finally:
                s.close()
        table_hub.send(f.who.id, write({"type": "finished", "place": f.place, "field": f.field, "coins": coins}))
