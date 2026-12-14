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
"""``Seat``: one side of a ``MatchRoom``: a player and the socket they are
on now, which changes when they reconnect, or the server's bot."""


class Seat:
    def __init__(self, username, name, deck, trophies, session):
        self.username = username
        self.name = name
        self.deck = deck
        self.trophies = trophies
        self.session = session
        # Ticks at which this seat's recent plays arrived, for flood
        # detection.
        self.recent = [0] * 8
        self.recent_count = 0
        self.rejected = 0
        self.floods = 0
        self.desyncs = 0

    def is_bot(self):
        return len(self.username) == 0
