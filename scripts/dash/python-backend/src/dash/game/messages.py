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
"""``Messages``: the game socket's outgoing JSON, written by hand in the Java
server's key order. Strings go through ``write``, so a player name can never
break a message."""
import json

from dash import rules
from dash.game import protocol


def write(text):
    return json.dumps(text, ensure_ascii=False)


def simple(type):
    return '{"type":"' + type + '"}'


def error(message):
    return '{"type":"' + protocol.ERROR + '","message":' + write(message) + "}"


def start(room, you, start_in):
    """``start_in`` is how many milliseconds of countdown are left; ``you``
    is -1 for a spectator."""
    names = ",".join(write(s.name) for s in room.seats)
    runners = ",".join(write(s.runner) for s in room.seats)
    # A bot has no account, so no username: an empty one, which a client
    # knows not to call.
    players = ",".join(write(s.username if s.username is not None else "") for s in room.seats)
    return ('{"type":"' + protocol.START + '","race":"' + room.id + '","level":' + write(room.level)
            + ',"seed":"' + str(room.match.seed) + '","you":' + str(you) + ',"names":[' + names
            + '],"runners":[' + runners + '],"players":[' + players + '],"rules":' + write(rules.RULES_VERSION)
            + ',"tick":' + str(room.tick()) + ',"startIn":' + str(max(0, start_in)) + ',"log":'
            + write(inputs(room.log, 0)) + "}")


def ticks(through, log, frm):
    return ('{"type":"' + protocol.TICKS + '","t":' + str(through) + ',"i":' + write(inputs(log, frm)) + "}")


def hash(tick, value):
    return '{"type":"' + protocol.HASH + '","t":' + str(tick) + ',"h":"' + hex_of(value) + '"}'


def hex_of(value):
    """``Long.toHexString``: the 64 bits, unsigned."""
    return format(value & 0xFFFFFFFFFFFFFFFF, "x")


def party(code, url, level, host, names, players):
    """``players`` are the members' usernames, in the order of ``names``:
    what a client addresses voice signaling to."""
    return ('{"type":"' + protocol.PARTY + '","code":' + write(code) + ',"url":' + write(url) + ',"level":'
            + write(level) + ',"host":' + write(host) + ',"names":[' + _array(names) + '],"players":['
            + _array(players) + "]}")


def _array(items):
    return ",".join(write(i) for i in items)


def emote(frm, id):
    return '{"type":"' + protocol.EMOTE + '","from":' + write(frm) + ',"id":' + write(id) + "}"


def chat(frm, text):
    return '{"type":"' + protocol.CHAT + '","from":' + write(frm) + ',"text":' + write(text) + "}"


def voice(frm, data):
    """WebRTC signaling, relayed untouched: ``data`` is an offer, an answer
    or an ICE candidate, opaque to the server."""
    return '{"type":"' + protocol.VOICE + '","from":' + write(frm) + ',"data":' + write(data) + "}"


def mute(frm, on):
    return '{"type":"' + protocol.MUTE + '","from":' + write(frm) + ',"on":' + ("true" if on else "false") + "}"


def end(race_id, places, scores, trophies, coins):
    return ('{"type":"' + protocol.END + '","race":"' + race_id + '","places":"' + join(places) + '","scores":"'
            + join(scores) + '","trophies":' + str(trophies) + ',"coins":' + str(coins) + "}")


def inputs(log, frm):
    """Inputs as ``tick,seat,bits`` joined by ``;``, the replay's own
    format."""
    return ";".join("%d,%d,%d" % (e[0], e[1], e[2]) for e in log[frm:])


def join(values):
    return ",".join(str(v) for v in values)
