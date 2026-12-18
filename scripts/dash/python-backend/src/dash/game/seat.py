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
"""``Seat``: one runner of a ``RaceRoom``: a player and the socket they are
on now, which changes when they reconnect, or one of the server's bots."""


class Seat:
    def __init__(self, username, name, runner, trophies, session):
        self.username = username
        self.name = name
        self.runner = runner
        self.trophies = trophies
        self.session = session
        # Ticks at which this seat's recent inputs arrived, for flood
        # detection.
        self.recent = [0] * 16
        self.recent_count = 0
        self.floods = 0
        self.desyncs = 0
        # The player left the race; their runner keeps going with no input.
        self.left = False

    def is_bot(self):
        return len(self.username) == 0
