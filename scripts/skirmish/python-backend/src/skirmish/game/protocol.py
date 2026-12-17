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
"""``GameProtocol``: the game socket's message types and numbers, spelled as
the Java ``shared`` module spells them."""
from skirmish.rules import GameProtocol

QUEUE = str(GameProtocol.QUEUE)
CHALLENGE = str(GameProtocol.CHALLENGE)
CANCEL = str(GameProtocol.CANCEL)
PLAY = str(GameProtocol.PLAY)
EMOTE = str(GameProtocol.EMOTE)
SYNC = str(GameProtocol.SYNC)
RESUME = str(GameProtocol.RESUME)
LEAVE = str(GameProtocol.LEAVE)
SPECTATE = str(GameProtocol.SPECTATE)
PING = str(GameProtocol.PING)

READY = str(GameProtocol.READY)
QUEUED = str(GameProtocol.QUEUED)
START = str(GameProtocol.START)
TICKS = str(GameProtocol.TICKS)
HASH = str(GameProtocol.HASH)
END = str(GameProtocol.END)
FLAG = str(GameProtocol.FLAG)
ERROR = str(GameProtocol.ERROR)
PONG = str(GameProtocol.PONG)
KICKED = str(GameProtocol.KICKED)

INPUT_DELAY = int(GameProtocol.INPUT_DELAY)
HASH_EVERY = int(GameProtocol.HASH_EVERY)
