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

from skirmish import rules
from skirmish.game import protocol


def write(text):
    return json.dumps(text, ensure_ascii=False)


def simple(type):
    return '{"type":"' + type + '"}'


def error(message):
    return '{"type":"' + protocol.ERROR + '","message":' + write(message) + "}"


def start(room, you):
    """``you`` is -1 for a spectator."""
    s0 = room.seats[0]
    s1 = room.seats[1]
    return ('{"type":"' + protocol.START + '","match":"' + room.id + '","seed":"' + str(room.match.seed)
            + '","you":' + str(you) + ',"deck0":' + write(",".join(s0.deck)) + ',"deck1":'
            + write(",".join(s1.deck)) + ',"name0":' + write(s0.name) + ',"name1":' + write(s1.name)
            + ',"trophies0":' + str(s0.trophies) + ',"trophies1":' + str(s1.trophies) + ',"rules":'
            + write(rules.RULES_VERSION) + ',"tick":' + str(room.match.tick()) + ',"log":'
            + write(commands(room.log, 0)) + "}")


def ticks(through, log, frm):
    return ('{"type":"' + protocol.TICKS + '","t":' + str(through) + ',"c":' + write(commands(log, frm)) + "}")


def hash(tick, value):
    return '{"type":"' + protocol.HASH + '","t":' + str(tick) + ',"h":"' + rules.hex_hash(value) + '"}'


def emote(player, id):
    return '{"type":"' + protocol.EMOTE + '","player":' + str(player) + ',"id":' + write(id) + "}"


def end(result, crowns0, crowns1, trophies, coins, match_id):
    return ('{"type":"' + protocol.END + '","result":' + str(result) + ',"crowns0":' + str(crowns0)
            + ',"crowns1":' + str(crowns1) + ',"trophies":' + str(trophies) + ',"coins":' + str(coins)
            + ',"match":"' + match_id + '"}')


def commands(log, frm):
    """Commands joined by ``;``, in the replay format."""
    out = []
    for i in range(frm, int(log.size())):
        out.append(rules.encode_command(log.get(i)))
    return ";".join(out)
