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
"""``Timing``: how long the online tables wait for things, in milliseconds.
The tests use ``instant()``, so a game runs as fast as it is ticked."""


class Timing:
    def __init__(self):
        self.turn_millis = 20000
        self.bot_min_millis = 700
        self.bot_max_millis = 2200
        self.next_hand_millis = 3000
        self.first_hand_millis = 2000
        self.lobby_millis = 15000
        self.field = 12

    @staticmethod
    def instant():
        t = Timing()
        t.turn_millis = 20000
        t.bot_min_millis = 0
        t.bot_max_millis = 0
        t.next_hand_millis = 0
        t.first_hand_millis = 0
        t.lobby_millis = 0
        return t

    def bot_millis(self, random):
        span = self.bot_max_millis - self.bot_min_millis
        return self.bot_min_millis + (0 if span <= 0 else int(random.nextInt(span)))
