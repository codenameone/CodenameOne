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
"""``table.RoyaleGameTest``, ported."""
from java.com.codenameone.examples.tells.poker import Bot, Personality, SeededRandom

from tells.table.royale_game import Out, RoyaleGame
from tells.table.seated import Seated
from tells.table.timing import Timing


def test_a_royale_ends_with_one_winner_and_every_place_given():
    styles = list(Personality.values())
    field = [Seated("bot:%d" % i, "Bot %d" % i, Bot(styles[i % len(styles)], SeededRandom(i + 1)), 1000)
             for i in range(18)]
    g = RoyaleGame("t", "ROYALE", field, Timing.instant(), 42, 0)
    places = set()
    now = 0
    step = 0
    while step < 200000 and not g.over():
        now += 50
        out = Out()
        g.tick(now, out)
        for f in out.finished:
            assert f.place not in places, "place %d given twice" % f.place
            places.add(f.place)
            assert f.field == 18
        step += 1
    assert g.over(), "the royale never finished"
    assert places == set(range(1, 19))
